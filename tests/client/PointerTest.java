import com.orinel.unicraft.client.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;

class PointerTest {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        var binding = new KeyMapping("key.unicraft.keyboard", InputConstants.KEY_T, KeyMapping.Category.MISC);
        Keys.INSTANCE.setKeyboard(binding);
        var plain = new KeyEvent(InputConstants.KEY_T, 't', 0, false);
        var ctrl = new KeyEvent(InputConstants.KEY_T, 't', 64, false);
        check(!Keys.INSTANCE.isKeyboard(plain) && Keys.INSTANCE.isKeyboard(ctrl));
        var chat = new KeyMapping("test.chat", InputConstants.KEY_T, KeyMapping.Category.MISC);
        KeyMapping.click(InputConstants.getKey(plain));
        check(chat.consumeClick());
        var move = new KeyMapping("test.walk", InputConstants.KEY_W, KeyMapping.Category.MOVEMENT);
        var key = InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_W);
        KeyMapping.set(key, true);
        check(move.isDown());
        KeyMapping.releaseAll();
        check(!move.isDown());
        binding.setKey(key);
        check(!Keys.INSTANCE.isKeyboard(ctrl));
        check(Keys.INSTANCE.isKeyboard(new KeyEvent(InputConstants.KEY_W, 'w', 128, false)));
        var gate = new CaptureKeys();
        var control = new KeyEvent(224, 0, 64, false);
        check(!gate.getActive() && gate.modifiers(plain, true) == null);
        gate.begin();
        check(gate.getActive());
        check(gate.modifiers(ctrl, false) == null);
        check(gate.modifiers(new KeyEvent(InputConstants.KEY_T, 't', 64, true), true) == null);
        check(gate.modifiers(control, false) == null);
        check(gate.modifiers(control, true) == 64);
        check(gate.modifiers(ctrl, true) == 64);
        gate.end();
        check(!gate.getActive() && gate.modifiers(ctrl, false) == null);
        gate.begin();
        check(gate.modifiers(ctrl, false) == null && gate.modifiers(ctrl, true) == 0);
        check(gate.modifiers(new KeyEvent(225, 0, 1, false), true) == 1);
        check(gate.modifiers(new KeyEvent(225, 0, 0, false), false) == 0);
        System.out.println("Pointer-only mode, Ctrl activation, chat, movement release, rebinding and capture reset passed");
    }
}
