import com.orinel.unicraft.client.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.input.MouseButtonInfo;

class WindowTest {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        var panels = Desktop.INSTANCE.getPanels();
        var bar = PanelHotbar.INSTANCE;
        var panel = new Panel(0);
        var other = new Panel(1);
        panels.add(panel);
        panels.add(other);
        check(new MouseButtonInfo(1,0).isLeftMouse());
        check(new MouseButtonInfo(3,0).isRightMouse());
        var pick = new MouseButtonInfo(2,1);
        check(pick.isMiddleMouse() && pick.hasShiftDown());
        check(!bar.store(panel,9));
        check(bar.store(panel,8));
        check(!bar.store(other,8) && !bar.store(panel,1));
        var json = Desktop.INSTANCE.getJson();
        var saved = json.fromJson(json.toJson(panel.layout()),Layout.class);
        check(saved.panel(0).getHotbar() == 8);
        check(json.fromJson("{\"width\":2}", Layout.class).panel(0).getHotbar() == null);
        panel.setHotbar(null);
        panel.setX(7);
        panel.scaleBy(2);
        panel.restore(saved);
        check(bar.stored(8) == panel && panel.getX() == 0 && panel.getWidth() == 2);
        panel.setHotbar(null);
        check(bar.stored(8) == null);
        var forward = new Vec3(0,0,-1);
        var ray = new Ray(new Vec3(.5,100.5,2),forward);
        var hit = Spatial.INSTANCE.intersect(ray,panel,false);
        check(hit.getU() == .75 && hit.getV() == .25 && hit.getRegion() == Region.CONTENT);
        var outside = new Ray(new Vec3(3,97,2),forward);
        check(Spatial.INSTANCE.intersect(outside,panel,false) == null);
        var drag = Spatial.INSTANCE.intersect(outside,panel,true);
        check(drag.getU() > .99 && drag.getV() > .99 && drag.getU() < 1 && drag.getV() < 1);
        panel.setRoll(90);
        var rotated = Spatial.INSTANCE.intersect(ray,panel,false);
        check(Math.abs(rotated.getV()-.75)<1e-5);
        System.out.println("Window bindings, layout, button mapping and drag geometry passed");
    }
}
