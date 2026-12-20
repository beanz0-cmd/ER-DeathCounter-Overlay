package autodeathcounter;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Objects;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

public class Overlay extends Application {
    // Constants
	private static final File CONFIG_DIR = PathsUtil.resolveConfigDir();
    private static final File OVERLAY_CONF_FILE = new File(CONFIG_DIR, "overlay.conf");
    private static final File DEFAULT_ER_DIR = PathsUtil.resolveEldenRingDir();
    private static final File SAVE_FILE_DIR = new File(CONFIG_DIR, "savefile.conf");
    private static final File LAST_SLOT_DIR = new File(CONFIG_DIR, "last_used_slot.conf");
    private static final File DEATH_OFFSETS_FILE = new File(CONFIG_DIR, "death_offsets.conf");

    // Manual death corrections for deaths the game doesn't record (e.g. NPC invaders).
    // Key: "<save file path>|<slot>|<character name>" -> number of extra deaths.
    private final Properties deathOffsets = new Properties();

    // DeathCount-Related
    private List<SaveProfile> profiles = new ArrayList<>();
    private boolean shuttingDown;
    private int currentFocusedSlot = -1;
    private boolean writeLastSlot;

    // Timer
    private ScheduledExecutorService saveFileWatcher;
    private volatile FileTime lastModifiedTime;
    private volatile long saveGeneration;
    
    // JavaFx - Overlay
    private Label focusedSlotLabel = new Label("No Slot selected");
    private Label deathCountLabel = new Label("Deaths: -");
    private Stage overlayStage = null;
    private VBox root;
    
    // Overlay - Config
    private double baseWidth;
	private double baseHeight;
	private double scale = 1.0;
	private static final double BASE_FONT_SIZE_BIG = 28;
	private static final double BASE_FONT_SIZE_SMALL = 10;
    
    // JavaFx - SlotSelection
	private Stage slotStage = null;
    private ComboBox<Integer> slotSelector;
    private final Label nameLabel = new Label("Name: \t\t-");
    private final Label levelLabel = new Label("Level: \t\t-");
    private final Label timeLabel = new Label("Playtime: \t\t-");
    private final Label deathLabel = new Label("Deaths: \t\t-");
    private static final Label INFO_LABEL = new Label(
    		"-------------------------------------------------------------------------" +
    		"\nHOTKEY INFO:" + "\n" +
    		"\nMove Overlay \nUp/Down/Left/Right: \t\t" + NativeKeyEvent.getKeyText(NativeKeyEvent.VC_CONTROL) + " and " + "🠕" + "/" +
			"🠗" + "/" + "🠔" +
			"/" + "🠖" + " or \n\t\t\t\t\t\thold ALT and drag with mouse" + "\n" +
			"\nChange Opacity +/-: \t\t" + NativeKeyEvent.getKeyText(NativeKeyEvent.VC_CONTROL)+ " and " + NativeKeyEvent.getKeyText(NativeKeyEvent.VC_T) + 
			"/" + NativeKeyEvent.getKeyText(NativeKeyEvent.VC_R) + "\n" +
			"\nOpen or Close Slot Viewer: \t" + NativeKeyEvent.getKeyText(Hotkeys.OPEN_CONFIG_KEY) +
			"\n\nResize +/-: \t\t\t\t" + NativeKeyEvent.getKeyText(NativeKeyEvent.VC_CONTROL) + " and +/- (or Numpad +/-)" +
			"\n\nManual death +1/-1: \t\t" + NativeKeyEvent.getKeyText(NativeKeyEvent.VC_CONTROL) + " and " +
			NativeKeyEvent.getKeyText(Hotkeys.DEATH_PLUS_KEY) + "/" + NativeKeyEvent.getKeyText(Hotkeys.DEATH_MINUS_KEY) +
			"\n\t\t\t\t\t\t(for deaths the game doesn't count, e.g. NPC invaders)" +
			"\n\nClosing the Overlay: \t\t" + NativeKeyEvent.getKeyText(Hotkeys.CLOSE_OVERLAY_KEY) +
            "\n\nDeath count: \t\tRead directly from the selected save file"
			+ "\n-------------------------------------------------------------------------"
    		);

    // Save-File
    private volatile File saveFile = null;
    
    //Hotkeys
    private Hotkeys hotkeys;
    
public void start(Stage primaryStage) throws Exception {
        //Init-Call----------------------------------------------\\
        saveFile = loadSaveFileDir();
        if(saveFile == null) {
        	saveFile = openSaveFileDialog(primaryStage);        	
        }
        if(saveFile != null) {
        		saveFileDir(saveFile);
        } else {
        	saveFile = null;
        }
        
        writeLastSlot = loadLastSlot();
        loadDeathOffsets();

        Parser parser = new Parser();
        try {
            profiles = parser.extractProfiles(saveFile);
        } catch (IOException ex) {
            System.err.println("Could not read initial save: " + ex.getMessage());
            profiles = List.of();
        }

        if (profiles.isEmpty()) {
            Platform.runLater(() -> {
                focusedSlotLabel.setText("No Slot selected");
                deathCountLabel.setText("Deaths: -");
            });
        }

        if (saveFile != null && saveFile.exists()) {
            startFileWatcher(parser);
        }

        startOverlay();

        createSlotSelection();
        applyProfiles(profiles);
        
        Logger logger = Logger.getLogger(GlobalScreen.class.getPackage().getName()); //Debug
        logger.setLevel(Level.OFF);
        logger.setUseParentHandlers(false);
        
        try {
        	if(!GlobalScreen.isNativeHookRegistered()) {
        		GlobalScreen.registerNativeHook();
        	}
        	hotkeys = new Hotkeys(this);
        	GlobalScreen.addNativeKeyListener(hotkeys);
        } catch (NativeHookException e) {
        	e.printStackTrace();
        }
        
        overlayStage.setOnCloseRequest(e -> {
            e.consume();
            requestShutdown();
        });
    }

    @Override
    public void stop() {
        cleanUpAndExit();
    }

    /** Called on the JavaFX Application Thread, including from global hotkeys. */
    public void requestShutdown() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::requestShutdown);
            return;
        }
        cleanUpAndExit();
        Platform.exit();
    }

    private void cleanUpAndExit() {
        if (shuttingDown) return;
        shuttingDown = true;

        if (writeLastSlot && currentFocusedSlot >= 0) {
            saveLastSlot(currentFocusedSlot);
        }
        if (saveFileWatcher != null) saveFileWatcher.shutdownNow();
        try {
            if (hotkeys != null) GlobalScreen.removeNativeKeyListener(hotkeys);
            if (GlobalScreen.isNativeHookRegistered()) GlobalScreen.unregisterNativeHook();
        } catch (NativeHookException ex) {
            System.err.println("Could not unregister native hook: " + ex.getMessage());
        }
    }

    public void shutdownExecutors() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::cleanUpAndExit);
        } else {
            cleanUpAndExit();
        }
    }

    public void toggleSlotSelection() {
        if (slotStage == null) {
           slotStage = createSlotSelectionStage();
        }
        
        if (slotStage.isShowing()) {
            slotStage.hide();
        } else {
            slotStage.show();
            slotStage.toFront();
        }
    }
    
    public void setDragEnabled(boolean enabled) {
        if (root != null) root.setMouseTransparent(!enabled);
    }

    public void moveOverlay(double dx, double dy) {
        if (overlayStage == null) return;
        overlayStage.setX(overlayStage.getX() + dx);
        overlayStage.setY(overlayStage.getY() + dy);
        saveOverlayConfig();
    }

    public void changeScale(double delta) {
        if (overlayStage == null) return;
        scale = Math.max(0.5, Math.min(10.0, scale + delta));
        root.setPrefWidth(baseWidth * scale);
        root.setPrefHeight(baseHeight * scale);
        deathCountLabel.setFont(Font.font("Prince Valiant", FontWeight.BOLD, BASE_FONT_SIZE_BIG * scale));
        focusedSlotLabel.setFont(Font.font("Prince Valiant", BASE_FONT_SIZE_SMALL * scale));
        overlayStage.sizeToScene();
        clampToVisible(overlayStage);
        saveOverlayConfig();
    }

    public void changeOpacity(double delta) {
        if (overlayStage == null) return;
        double opacity = Math.max(0.1, Math.min(1.0, overlayStage.getOpacity() + delta));
        overlayStage.setOpacity(opacity);
        saveOverlayConfig();
    }

    // Slot selector ------------------------------------------------------------
    private void createSlotSelection() {
        if (slotStage != null) return;
        slotStage = createSlotSelectionStage();
        slotStage.show();
    }

    private Stage createSlotSelectionStage() {
    	
    	Stage stage = new Stage();
    	stage.setTitle("Slot Viewer");
    	
        Label selectorLabel = new Label("Select Slot:");
    	
    	slotSelector = new ComboBox<>();
    	
        for (SaveProfile p : profiles) {
            if (p.active) slotSelector.getItems().add(p.slot);
        }
        
        slotSelector.setOnAction(e -> {
            Integer selectedSlot = slotSelector.getSelectionModel().getSelectedItem();
            if(selectedSlot != null) {
                setCurrentFocusedSlot(selectedSlot);
                updateSlotInfo(selectedSlot);
            }
        });
        
        Button closeBtn = new Button("Close");
        closeBtn.setStyle("-fx-background-color: #E6E6FA");
        closeBtn.setOnAction(e -> { 
            stage.hide();
        });

        Button selectBtn = new Button("Select Save File");
        selectBtn.setStyle("-fx-background-color: #E6E6FA");
        selectBtn.setOnAction(e -> {
        	try {
        		File f = openSaveFileDialog(stage);
        		if(f == null) {
        			return;
        		}
        		setSaveFile(f);
        		saveFileDir(f);
        		//refreshProfiles();
            } catch (Exception ex) {
                System.err.println("Could not load selected save file: " + ex.getMessage());
            }
        });
        
        Button helpBtn = new Button("Help");
        helpBtn.setOnAction(e -> {
        	boolean show = !INFO_LABEL.isVisible();
        	
        	INFO_LABEL.setVisible(show);
        	INFO_LABEL.setManaged(show);
        	
        	stage.sizeToScene();
        });
        
        Label space = new Label();
        
        Label saveSlot = new Label();

        CheckBox saveLastSlot = new CheckBox("Save current Slot");
        saveLastSlot.selectedProperty().addListener((obs, oldVal, newVal) -> {
        	if (newVal) {
        		writeLastSlot = true;
        		saveSlot.setText("Saving current slot on close...");
        		stage.sizeToScene();
        	} else {
                writeLastSlot = false;
                try { Files.deleteIfExists(LAST_SLOT_DIR.toPath()); }
                catch (IOException ex) { System.err.println("Could not clear saved slot: " + ex.getMessage()); }
                saveSlot.setText("");
        		stage.sizeToScene();
        	}
        });
        
        if (writeLastSlot) {
        	slotSelector.getSelectionModel().select(Integer.valueOf(currentFocusedSlot));
        	saveLastSlot.setSelected(true);
        }
        
        selectorLabel.setTextFill(Color.web("#FFF0F5"));
        slotSelector.setStyle("-fx-text-fill: #FFF0F5; -fx-prompt-text-fill: #FFF0F5; -fx-background-color: #E6E6FA");
        
        nameLabel.setTextFill(Color.web("#FFF0F5"));
        levelLabel.setTextFill(Color.web("#FFF0F5"));
        timeLabel.setTextFill(Color.web("#FFF0F5"));
        deathLabel.setTextFill(Color.web("#FFF0F5"));
        
        saveLastSlot.setStyle("-fx-text-fill: #FFF0F5; -fx-prompt-text-fill: #FFF0F5;");
        saveSlot.setTextFill(Color.web("#FFF0F5"));
        
        INFO_LABEL.setTextFill(Color.web("#CDC1C5"));
        INFO_LABEL.setWrapText(true);
        INFO_LABEL.setVisible(false);
        INFO_LABEL.setManaged(false);
        
        GridPane grid = new GridPane();
        grid.setPadding(new Insets(10));
        grid.setVgap(5);
        grid.setHgap(5);
        grid.setStyle("-fx-padding: 20; -fx-font-size: 14; -fx-background-color: #000;");
        
        grid.add(selectorLabel, 0, 0);
        grid.add(slotSelector, 1, 0);
        grid.add(nameLabel, 0, 1);
        grid.add(levelLabel, 0, 2);
        grid.add(timeLabel, 0, 3);
        grid.add(deathLabel, 0, 4);
        grid.add(space, 0, 5, 2, 1);
        grid.add(saveLastSlot, 0, 6);
        grid.add(saveSlot, 0, 7);
        grid.add(INFO_LABEL, 0, 8);
        grid.add(selectBtn, 0, 9);
        grid.add(helpBtn, 1, 9);
        grid.add(closeBtn, 2, 9);

        Scene sc = new Scene(grid);
        stage.setScene(sc);
        stage.sizeToScene();
        stage.setAlwaysOnTop(true);
        stage.setOnCloseRequest(e -> {
            e.consume();
            stage.hide();
        });
        return stage;
    }

    private void applyProfiles(List<SaveProfile> latest) {
        // Must only be called on the JavaFX Application Thread.
        profiles = List.copyOf(latest);
        List<Integer> activeSlots = profiles.stream().filter(p -> p.active)
                .map(p -> p.slot).toList();
        if (isSlotUIReady() && !slotSelector.getItems().equals(activeSlots)) {
            slotSelector.getItems().setAll(activeSlots);
        }

        if (!activeSlots.contains(currentFocusedSlot)) {
            currentFocusedSlot = activeSlots.isEmpty() ? -1 : activeSlots.get(0);
        }
        if (isSlotUIReady()) {
            Integer selected = slotSelector.getSelectionModel().getSelectedItem();
            if (currentFocusedSlot >= 0 && !Objects.equals(selected, currentFocusedSlot)) {
                slotSelector.getSelectionModel().select(Integer.valueOf(currentFocusedSlot));
            }
        }

        if (currentFocusedSlot >= 0) {
            updateSlotInfo(currentFocusedSlot);
        } else {
            focusedSlotLabel.setText("No Slot selected");
            deathCountLabel.setText("Deaths: -");
            nameLabel.setText("Name: 		-");
            levelLabel.setText("Level: 		-");
            timeLabel.setText("Playtime: 		-");
            deathLabel.setText("Deaths: 		-");
        }
    }

	private void updateSlotInfo(int slot) {
        SaveProfile profile = profiles.stream().filter(p -> p.slot == slot).findFirst().orElse(null);
        if (profile != null) {
            nameLabel.setText("Name: \t\t" + profile.name);
            levelLabel.setText("Level: \t\t" + profile.level);
            timeLabel.setText("Playtime: \t\t" + profile.formatTime());
            int displayedDeaths = displayedDeaths(profile);
            int offset = getDeathOffset(profile);
            String deathText = displayedDeaths < 0 ? "-"
                    : offset > 0 ? displayedDeaths + " (" + profile.deaths + " + " + offset + " manual)"
                    : Integer.toString(displayedDeaths);
            deathLabel.setText("Deaths: \t\t" + deathText);

            updateOverlayLabels(slot, profile);
        }
    }

    private void updateOverlayLabels(int slot, SaveProfile profile) {
        focusedSlotLabel.setText("Slot " + slot + " - " + profile.name);

        int displayedDeaths = displayedDeaths(profile);
        if (displayedDeaths >= 0) {
            deathCountLabel.setText("Deaths: " + displayedDeaths);
        } else {
            deathCountLabel.setText("Loading...");
        }
    }
    
    private double pressOffsetX, pressOffsetY;
    
    private void startOverlay() {
        overlayStage = new Stage();
	    
        
        root = new VBox(focusedSlotLabel, deathCountLabel);
        root.setAlignment(Pos.CENTER);
        root.setPadding(new Insets(10));
		root.setBackground(new Background(new BackgroundFill(Color.rgb(30, 30, 30, 0.8), new CornerRadii(20), Insets.EMPTY)));

        root.setMouseTransparent(true);
		root.setPickOnBounds(false);
		
		Scene scene = new Scene(root);
		scene.setFill(Color.TRANSPARENT);
		
		scene.setOnMouseMoved(e -> {if(e.isAltDown()){scene.setCursor(Cursor.OPEN_HAND);}else{scene.setCursor(Cursor.DEFAULT);};});
		scene.setOnMousePressed(e -> {
			if(!e.isAltDown()) return;
			pressOffsetX = e.getSceneX();
			pressOffsetY = e.getSceneY();
			scene.setCursor(Cursor.CLOSED_HAND);
		});
		scene.setOnMouseDragged(e -> {
			if(!e.isAltDown()) return;
		    overlayStage.setX((e.getScreenX() - pressOffsetX));
		    overlayStage.setY((e.getScreenY() - pressOffsetY));
		});
		scene.setOnMouseReleased(e -> {
			scene.setCursor(Cursor.DEFAULT);
			clampToVisible(overlayStage);
			saveOverlayConfig();
		});

        overlayStage.initStyle(StageStyle.TRANSPARENT);
		overlayStage.setAlwaysOnTop(true);
		overlayStage.setScene(scene);
		overlayStage.setMinWidth(200);
		overlayStage.setMinHeight(75);
		overlayStage.setMaxWidth(1900);
		overlayStage.setMaxHeight(1100);
        overlayStage.show();
        
        Screen s = getScreenFor(overlayStage);
        Rectangle2D vb = s.getVisualBounds();
        overlayStage.setX(vb.getMaxX() - 210);
        overlayStage.setY(vb.getMinY() + 10);
        
        wireAutoClamp(overlayStage);
        clampToVisible(overlayStage);
        
        overlayStage.toFront();
               
        initBaseSize();
        loadOverlayConfig();
        
      //Finish-loading--------------------------\\
        Platform.runLater(() -> {
        	root.setPrefWidth(baseWidth * scale);
		    root.setPrefHeight(baseHeight * scale);
		    
		    DropShadow glow = new DropShadow();
		    glow.setOffsetX(0);
		    glow.setOffsetY(0);
		    glow.setRadius(12);
		    glow.setColor(Color.rgb(240, 0, 25, 0.7));
		    
		    deathCountLabel.setFont(Font.font("Prince Valiant", FontWeight.BOLD, BASE_FONT_SIZE_BIG * scale));
		    deathCountLabel.setTextFill(Color.web("#FF4444"));
		    deathCountLabel.setEffect(glow);
		    focusedSlotLabel.setFont(Font.font("Prince Valiant", BASE_FONT_SIZE_SMALL * scale));
		    focusedSlotLabel.setTextFill(Color.web("#B0BEC5"));
		    
		    overlayStage.setWidth(baseWidth * scale);
		    overlayStage.setHeight(baseHeight * scale);
		    overlayStage.setOpacity(overlayStage.getOpacity());
		    
		    clampToVisible(overlayStage);
        });
        
    }

    /**
     * Returns the screen the stage is mainly on: the screen containing the window's center,
     * otherwise the screen with the largest overlap, otherwise the primary screen.
     * (Screen.getScreensForRectangle() returns screens in system order, so taking its first
     * entry would snap the window back whenever it straddles two monitors.)
     */
    public static Screen getScreenFor(Stage stage) {
    	double x = stage.getX();
    	double y = stage.getY();
    	if (!Double.isFinite(x) || !Double.isFinite(y)) return Screen.getPrimary();
    	double w = Double.isFinite(stage.getWidth()) ? Math.max(1, stage.getWidth()) : 1;
    	double h = Double.isFinite(stage.getHeight()) ? Math.max(1, stage.getHeight()) : 1;
    	double cx = x + w / 2.0;
    	double cy = y + h / 2.0;

    	Screen best = null;
    	double bestArea = 0;
    	for (Screen s : Screen.getScreens()) {
    		Rectangle2D b = s.getBounds();
    		if (b.contains(cx, cy)) return s;
    		double ix = Math.min(b.getMaxX(), x + w) - Math.max(b.getMinX(), x);
    		double iy = Math.min(b.getMaxY(), y + h) - Math.max(b.getMinY(), y);
    		if (ix > 0 && iy > 0 && ix * iy > bestArea) {
    			bestArea = ix * iy;
    			best = s;
    		}
    	}
    	return best != null ? best : Screen.getPrimary();
    }
    
    public static void clampToVisible(Stage stage) {
    	Screen s = getScreenFor(stage);
		Rectangle2D b = s.getVisualBounds();
		double nx = Math.max(b.getMinX(), Math.min(stage.getX(), b.getMaxX() - stage.getWidth()));
		double ny = Math.max(b.getMinY(), Math.min(stage.getY(), b.getMaxY() - stage.getHeight()));
		stage.setX(nx);
		stage.setY(ny);
		return;
	}
    
    public static void centerOnCurrentScreen(Stage stage) {
    	Screen s = getScreenFor(stage);
        Rectangle2D vb = s.getVisualBounds();
        double x = vb.getMinX() + (vb.getWidth()  - stage.getWidth())  / 2.0;
        double y = vb.getMinY() + (vb.getHeight() - stage.getHeight()) / 2.0;
        stage.setX(x);
        stage.setY(y);
    }
    
    public static void moveToMouseScreen(Stage stage) {
    	Robot r = new Robot();
    	double mx = r.getMouseX();
    	double my = r.getMouseY();
    	
    	Screen target = Screen.getScreensForRectangle(new Rectangle2D(mx, my, 1, 1)).stream().findFirst().orElse(Screen.getPrimary());
    	Rectangle2D vb = target.getVisualBounds();
    	stage.setX(vb.getMinX() + 20);
    	stage.setY(vb.getMinY() + 20);
    }

    public static void wireAutoClamp(Stage stage) {
    	Runnable clamp = () -> clampToVisible(stage);
    	stage.xProperty().addListener((obs, o, n) -> clamp.run());
    	stage.yProperty().addListener((obs, o, n) -> clamp.run());
    	stage.widthProperty().addListener((obs, o, n) -> clamp.run());
    	stage.heightProperty().addListener((obs, o, n) -> clamp.run());
    }
    
	//Helpers Overlay - Style/Config-----------------------------------------------------------------------\\
    private void initBaseSize() {
    	baseWidth = root.getWidth() > 0 ? root.getWidth() : 200;
    	baseHeight = root.getHeight() > 0 ? root.getHeight() : 75;
    }

    //Optional: Fade-Out-Timer-----------------------------------------------\\
//    private void startFadeOutTimer(Label label, int secondsDelay) {
//    	FadeTransition fade = new FadeTransition(Duration.seconds(2), label);
//		fade.setFromValue(1.0);
//		fade.setToValue(0.0);
//		fade.setDelay(Duration.seconds(secondsDelay));
//		fade.setOnFinished(e -> {
//			Platform.runLater(() -> {
//				root.getChildren().remove(label);
//			});
//		});
//		fade.play();
//    }
    
    private boolean loadLastSlot() {
    	if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();

	    if (!LAST_SLOT_DIR.exists()) {
	        return false;
	    }

	    try (BufferedReader br = new BufferedReader(new FileReader(LAST_SLOT_DIR))) {
	        String line;
	        while ((line = br.readLine()) != null) {
	            String[] parts = line.split("=");
	            if (parts.length != 2) continue;
	            String key = parts[0].trim();
	            String value = parts[1].trim();

	            if (key.equals("slot")) {
	            	setCurrentFocusedSlot(Integer.parseInt(value)); 
	            	return true;
	            };
	        }
	    } catch (IOException | NumberFormatException e) {
	        System.out.println("Error while loading slot configuration: " + e.getMessage());
	        e.printStackTrace();
	    }
	    return false;
    }
    
    // Manual death corrections ------------------------------------------------------------------------------\\
    /** Called by the Ctrl+PageUp/PageDown hotkeys on the JavaFX thread. delta = +1 or -1. */
    public void adjustDeathOffset(int delta) {
        if (currentFocusedSlot < 0 || saveFile == null) return;
        SaveProfile profile = profiles.stream().filter(p -> p.slot == currentFocusedSlot).findFirst().orElse(null);
        if (profile == null || profile.deaths < 0) return;

        // Never go below what the game itself counted.
        int next = Math.max(0, getDeathOffset(profile) + delta);
        String key = deathOffsetKey(profile);
        if (next == 0) deathOffsets.remove(key);
        else deathOffsets.setProperty(key, Integer.toString(next));
        saveDeathOffsets();
        updateSlotInfo(currentFocusedSlot);
    }

    private int displayedDeaths(SaveProfile profile) {
        return profile.deaths < 0 ? -1 : profile.deaths + getDeathOffset(profile);
    }

    private int getDeathOffset(SaveProfile profile) {
        if (saveFile == null) return 0;
        try {
            return Math.max(0, Integer.parseInt(deathOffsets.getProperty(deathOffsetKey(profile), "0").trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // The character name is part of the key so a new character in the same slot starts without a correction.
    private String deathOffsetKey(SaveProfile profile) {
        return saveFile.getAbsolutePath() + "|" + profile.slot + "|" + profile.name;
    }

    private void loadDeathOffsets() {
        if (!DEATH_OFFSETS_FILE.exists()) return;
        try (Reader r = Files.newBufferedReader(DEATH_OFFSETS_FILE.toPath(), StandardCharsets.UTF_8)) {
            deathOffsets.load(r);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("Could not load manual death corrections: " + e.getMessage());
        }
    }

    private void saveDeathOffsets() {
        if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();
        try (Writer w = Files.newBufferedWriter(DEATH_OFFSETS_FILE.toPath(), StandardCharsets.UTF_8)) {
            deathOffsets.store(w, "Manual death corrections (save file|slot|character = extra deaths)");
        } catch (IOException e) {
            System.err.println("Could not save manual death corrections: " + e.getMessage());
        }
    }

    private void saveLastSlot(int slot) {
    	if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();

		try (BufferedWriter bw = new BufferedWriter(new FileWriter(LAST_SLOT_DIR))) {
			bw.write("slot=" + slot + "\n"); 
			System.out.println("Successfully written last Slot to config");
        	
		} catch (IOException e) {
			System.out.println("Error while saving overlay configuration: " + e.getMessage());
		}
    }
    
    
    private void loadOverlayConfig() {
	    if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();

	    if (!OVERLAY_CONF_FILE.exists()) {
	        return;
	    }

	    try (BufferedReader br = new BufferedReader(new FileReader(OVERLAY_CONF_FILE))) {
	        String line;
	        while ((line = br.readLine()) != null) {
	            String[] parts = line.split("=");
	            if (parts.length != 2) continue;
	            String key = parts[0].trim();
	            String value = parts[1].trim();

	            switch (key) {
	                case "posX" -> overlayStage.setX(Double.parseDouble(value));
	                case "posY" -> overlayStage.setY(Double.parseDouble(value));
                    case "width" -> baseWidth = positiveOrDefault(Double.parseDouble(value), baseWidth);
                    case "height" -> baseHeight = positiveOrDefault(Double.parseDouble(value), baseHeight);
                    case "opacity" -> {
                        double parsed = Double.parseDouble(value);
                        if (Double.isFinite(parsed)) overlayStage.setOpacity(Math.max(0.1, Math.min(1, parsed)));
                    }
                    case "scale" -> {
                        double parsed = Double.parseDouble(value);
                        if (Double.isFinite(parsed)) scale = Math.max(0.5, Math.min(10, parsed));
                    }
	                default -> {}
	            }
	        }
	    } catch (IOException | NumberFormatException e) {
	        System.out.println("Error while loading overlay configuration: " + e.getMessage());
	        e.printStackTrace();
	    }
	}
    
    private static double positiveOrDefault(double value, double fallback) {
        return Double.isFinite(value) && value > 0 ? value : fallback;
    }

    private void saveOverlayConfig() {
		if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();

		try (BufferedWriter bw = new BufferedWriter(new FileWriter(OVERLAY_CONF_FILE))) {
			bw.write("posX=" + overlayStage.getX() + "\n");
			bw.write("posY=" + overlayStage.getY() + "\n");

			bw.write("width=" + baseWidth + "\n");
			bw.write("height=" + baseHeight + "\n");
        	bw.write("opacity=" + overlayStage.getOpacity() + "\n");
        	bw.write("scale=" + scale + "\n");
        	
		} catch (IOException e) {
			System.out.println("Error while saving overlay configuration: " + e.getMessage());
		}
	}
    
    private void saveFileDir(File saveFile) {
    	if(!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();
    	
    	try (BufferedWriter bw = new BufferedWriter(new FileWriter(SAVE_FILE_DIR))) {
    		if(saveFile != null && saveFile.exists()) {
    			bw.write(saveFile.getAbsolutePath());    			
    		} else {
    			return;
    		}
    	} catch (IOException e) {
    		e.printStackTrace();
    	}
    }
    
    private File loadSaveFileDir() {
    	if (!CONFIG_DIR.exists()) CONFIG_DIR.mkdirs();
	    if (!SAVE_FILE_DIR.exists()) return null;
	    
	    File saveFile = null;
	    
	    try (BufferedReader br = new BufferedReader(new FileReader(SAVE_FILE_DIR))) {
	    	String line = br.readLine();
	    	if(line == null || line.isBlank()) return null;	    	
	    	saveFile = new File(line.trim());
	    	return(saveFile.exists() ? saveFile : null);
	    } catch (IOException e) {
	    	e.printStackTrace();
	    }
	    return saveFile;
    }  
    
    //Helpers Initialization----------------------------------------------------------------------------------\\    
    private void startFileWatcher(Parser parser) {
        if (saveFileWatcher != null && !saveFileWatcher.isShutdown()) return;
        saveFileWatcher = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "eldenring-save-watcher");
            t.setDaemon(true);
            return t;
        });
        saveFileWatcher.scheduleWithFixedDelay(() -> {
            try {
                final File file = saveFile;
                final long generation = saveGeneration;
                if (file == null || !file.isFile()) return;

                FileTime before = Files.getLastModifiedTime(file.toPath());
                if (before.equals(lastModifiedTime)) return;
                List<SaveProfile> fresh = parser.extractProfiles(file);
                // Discard a snapshot if the game wrote again during parsing.
                FileTime after = Files.getLastModifiedTime(file.toPath());
                if (!before.equals(after) || generation != saveGeneration
                        || !file.equals(saveFile)) return;
                Platform.runLater(() -> {
                    if (shuttingDown || generation != saveGeneration || !file.equals(saveFile)) return;
                    lastModifiedTime = after;
                    applyProfiles(fresh);
                });
            } catch (IOException ex) {
                // A temporary write lock/incomplete save is expected occasionally.
                System.err.println("Save watcher: " + ex.getMessage());
            } catch (Exception ex) {
                System.err.println("Save watcher unexpected error: " + ex.getMessage());
            }
        }, 0, 2, TimeUnit.SECONDS);
    }

    private File openSaveFileDialog(Window ownerWindow) {
        FileChooser fC = new FileChooser();
        fC.setTitle("Choose Elden Ring Save-File");
        if(DEFAULT_ER_DIR != null && DEFAULT_ER_DIR.exists() && DEFAULT_ER_DIR.isDirectory()) fC.setInitialDirectory(DEFAULT_ER_DIR);
        fC.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Elden Ring Save Files (*.sl2;*.co2;*.mod)", "*.sl2", "*.co2", "*.mod"));
        fC.getExtensionFilters().add(
        		new FileChooser.ExtensionFilter("All Files", "*.*"));
        return (ownerWindow != null) ? fC.showOpenDialog(ownerWindow) : fC.showOpenDialog(null);
    }
    
    private boolean isSlotUIReady() {
    	return this.slotSelector != null;
    }
    
    //Getters and Setters------------------------------------------------------------------------------------\\
    public List<SaveProfile> getProfiles() {
        return List.copyOf(profiles);
    }

    public void setProfiles(List<SaveProfile> profiles) {
        applyProfiles(profiles);
    }

    public int getCurrentFocusedSlot() {
        return currentFocusedSlot;
    }

    public void setCurrentFocusedSlot(int currentFocusedSlot) {
        this.currentFocusedSlot = currentFocusedSlot;
    }

    public File getSaveFile() {
        return saveFile;
    }

    public void setSaveFile(File newFile) {
        if (Objects.equals(this.saveFile, newFile)) return;
        saveGeneration++;
        this.saveFile = newFile;
        lastModifiedTime = null;
        currentFocusedSlot = -1;
        applyProfiles(List.of());
        if (newFile != null && newFile.isFile()
                && (saveFileWatcher == null || saveFileWatcher.isShutdown())) {
            startFileWatcher(new Parser());
        }
    }
}
