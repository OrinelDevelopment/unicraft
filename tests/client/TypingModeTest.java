import com.orinel.unicraft.client.*;

class TypingModeTest {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        var json = Desktop.INSTANCE.getJson();
        var settings = json.fromJson("{\"frames\":false}",Settings.class).sanitize();
        check(settings.getKeyboardMode() == KeyboardMode.SHORTCUT && !settings.getFrames());
        for (var mode : KeyboardMode.values()) {
            check(mode == settings.getKeyboardMode());
            check(!mode.probe(SourceKind.VM));
            check(mode.probe(SourceKind.DISPLAY) == (mode == KeyboardMode.TEXT_FIELDS));
            check(mode.probe(SourceKind.WINDOW) == (mode == KeyboardMode.TEXT_FIELDS));
            settings.setKeyboardMode(mode.next());
            settings = json.fromJson(json.toJson(settings),Settings.class).sanitize();
        }
        check(settings.getKeyboardMode() == KeyboardMode.SHORTCUT);
        check(json.fromJson("{\"keyboardMode\":\"unknown\"}",Settings.class).sanitize()
            .getKeyboardMode() == KeyboardMode.SHORTCUT);
        NativeBridge.INSTANCE.load();
        check(NativeBridge.INSTANCE.getVersion() == NativeBridge.ABI);
        check(NativeBridge.INSTANCE.input(0,PanelInput.TEXT_FOCUS,.5,.5,0) < 0);
        System.out.println("Mode cycling, persistence, legacy defaults, VM exclusion and inactive JNI session passed");
    }
}
