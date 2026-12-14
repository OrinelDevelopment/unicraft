import com.orinel.unicraft.client.*;
import java.util.*;

class KeyboardTest {
    static final List<String> lines = new ArrayList<>();
    static GuestKeyboard keyboard(GuestLayout layout) {
        lines.clear();
        return new GuestKeyboard(layout, lines::add);
    }
    static void expect(int... sequence) {
        var want = new ArrayList<String>();
        for (int n:sequence) want.add("{\"op\":\"edge\",\"code\":"+Math.abs(n)+",\"down\":"+(n>0)+"}");
        if (!lines.equals(want)) throw new AssertionError(lines+" expected "+want);
    }
    static void colon(GuestKeyboard k) {
        k.key(225,0,1,true,false);
        k.key(55,'.',1,true,false);
        k.text(':');
        k.key(55,'.',1,false,false);
        k.key(225,0,0,false,false);
    }
    public static void main(String[] args) {
        colon(keyboard(GuestLayout.DE)); expect(56,47,-47,-56);
        var raw=keyboard(GuestLayout.PHYSICAL);
        raw.key(224,0,64,true,false);
        raw.key(226,0,320,true,false);
        raw.key(6,'c',320,true,false);
        raw.key(6,'c',320,true,true);
        raw.key(6,'c',320,false,false);
        expect(59,58,8,-8);
        raw.reset();
        if (!lines.getLast().contains("reset")) throw new AssertionError();
        var de=keyboard(GuestLayout.DE);
        de.text('@'); expect(61,12,-12,-61);
        var us=keyboard(GuestLayout.US);
        colon(us); expect(56,41,-41,-56);
        us.text('y'); us.text('z'); us.text('!'); us.text('@');
        us.key(225,0,1,true,false);
        us.reset();
        us.text('x');
        for (var line:lines) System.out.println(line);
    }
}
