package autodeathcounter;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javafx.application.Platform;

import java.util.logging.Logger;

import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;

public class Hotkeys implements NativeKeyListener {
private static final Logger LOGGER = Logger.getLogger(Hotkeys.class.getName());
	
	//General-Key-Codes
	public final static int CLOSE_OVERLAY_KEY = NativeKeyEvent.VC_END;
	public final static int OPEN_CONFIG_KEY = NativeKeyEvent.VC_INSERT;
	
	//Move-Key-Codes
	public final static int MOVE_LEFT_KEY = NativeKeyEvent.VC_LEFT;
	public final static int MOVE_RIGHT_KEY = NativeKeyEvent.VC_RIGHT;
	public final static int MOVE_UP_KEY = NativeKeyEvent.VC_UP;
	public final static int MOVE_DOWN_KEY = NativeKeyEvent.VC_DOWN;
	
	//Size-Key-Codes
	// JNativeHook's VC_* codes are physical key positions (US layout), so VC_EQUALS/VC_MINUS
	// are the "´" and "ß" keys on a German keyboard, and 2.2.2 has no numpad +/- codes.
	// On Windows we therefore use the raw Windows virtual-key code, which follows the active
	// keyboard layout: VK_OEM_PLUS/VK_OEM_MINUS are the "+"/"-" keys on every layout.
	public final static int INCREASE_SIZE_KEY = NativeKeyEvent.VC_EQUALS; // fallback (non-Windows)
	public final static int DECREASE_SIZE_KEY = NativeKeyEvent.VC_MINUS;  // fallback (non-Windows)
	private static final boolean IS_WINDOWS =
			System.getProperty("os.name", "").toLowerCase().contains("win");
	private static final int VK_ADD = 0x6B;        // Numpad +
	private static final int VK_SUBTRACT = 0x6D;   // Numpad -
	private static final int VK_OEM_PLUS = 0xBB;   // "+" key (any layout)
	private static final int VK_OEM_MINUS = 0xBD;  // "-" key (any layout)
	
	//Manual-Death-Correction-Key-Codes (Ctrl + key)
	public final static int DEATH_PLUS_KEY = NativeKeyEvent.VC_PAGE_UP;
	public final static int DEATH_MINUS_KEY = NativeKeyEvent.VC_PAGE_DOWN;

	//Opacity-Key-Codes
	public final static int INCREASE_OPA_KEY = NativeKeyEvent.VC_T;
	public final static int DECREASE_OPA_KEY = NativeKeyEvent.VC_R;
	
	//Overlay
	private final Overlay overlay;
	
    private final Set<Integer> heldOneShotKeys = ConcurrentHashMap.newKeySet();
	
	public Hotkeys (Overlay overlay) {
		this.overlay = overlay;
	}
	
    @Override
    public void nativeKeyPressed(NativeKeyEvent e) {
        int code = e.getKeyCode();

        if (code == NativeKeyEvent.VC_ALT) {
            Platform.runLater(() -> overlay.setDragEnabled(true));
        }
        if (code == OPEN_CONFIG_KEY && heldOneShotKeys.add(code)) {
            Platform.runLater(overlay::toggleSlotSelection);
            return;
        }
        if (code == CLOSE_OVERLAY_KEY && heldOneShotKeys.add(code)) {
            Platform.runLater(overlay::requestShutdown);
            return;
        }
        if (code == OPEN_CONFIG_KEY || code == CLOSE_OVERLAY_KEY) return;

        if (isOnlyCtrlPressed(e)) {
            if (code == DEATH_PLUS_KEY || code == DEATH_MINUS_KEY) {
                // One step per key press; holding the key down does not repeat.
                if (heldOneShotKeys.add(code)) {
                    int delta = code == DEATH_PLUS_KEY ? 1 : -1;
                    Platform.runLater(() -> overlay.adjustDeathOffset(delta));
                }
                return;
            }
            int sizeDirection = sizeDirection(e);
            if (sizeDirection != 0) {
                Platform.runLater(() -> overlay.changeScale(0.1 * sizeDirection));
                return;
            }
            switch (code) {
                case MOVE_LEFT_KEY -> Platform.runLater(() -> overlay.moveOverlay(-20, 0));
                case MOVE_RIGHT_KEY -> Platform.runLater(() -> overlay.moveOverlay(20, 0));
                case MOVE_UP_KEY -> Platform.runLater(() -> overlay.moveOverlay(0, -20));
                case MOVE_DOWN_KEY -> Platform.runLater(() -> overlay.moveOverlay(0, 20));
                case DECREASE_OPA_KEY -> Platform.runLater(() -> overlay.changeOpacity(-0.05));
                case INCREASE_OPA_KEY -> Platform.runLater(() -> overlay.changeOpacity(0.05));
                default -> { }
            }
        }
    }

    @Override
    public void nativeKeyReleased(NativeKeyEvent e) {
        heldOneShotKeys.remove(e.getKeyCode());
        if (e.getKeyCode() == NativeKeyEvent.VC_ALT) {
            Platform.runLater(() -> overlay.setDragEnabled(false));
        }
    }

	/** +1 = bigger, -1 = smaller, 0 = not a resize key. */
	private static int sizeDirection(NativeKeyEvent e) {
		if (IS_WINDOWS) {
			int vk = e.getRawCode();
			if (vk == VK_OEM_PLUS || vk == VK_ADD) return 1;
			if (vk == VK_OEM_MINUS || vk == VK_SUBTRACT) return -1;
			return 0;
		}
		if (e.getKeyCode() == INCREASE_SIZE_KEY) return 1;
		if (e.getKeyCode() == DECREASE_SIZE_KEY) return -1;
		return 0;
	}

	private boolean isOnlyCtrlPressed(NativeKeyEvent e) {
	    int modifiers = e.getModifiers();
	    return (modifiers & NativeKeyEvent.CTRL_MASK) != 0
	        && (modifiers & NativeKeyEvent.SHIFT_MASK) == 0
	        && (modifiers & NativeKeyEvent.ALT_MASK) == 0;
	}
	
    @Override
    public void nativeKeyTyped(NativeKeyEvent e) { }
}
