import com.orinel.unicraft.client.*;
import net.minecraft.world.phys.Vec3;

class ResizeTest {
    static SurfaceHit hit(Panel p, double x, double y, boolean dragging) {
        var ray = new Ray(new Vec3(x,100+y,3), new Vec3(0,0,-1));
        return Spatial.INSTANCE.intersect(ray,p,dragging);
    }
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        for (boolean framed : new boolean[]{true,false}) {
            var p = new Panel(0);
            p.setFramed(framed);
            var chrome = new Chrome(p.getWidth(),p.getHeight());
            double top = 1 + (framed ? chrome.getBar() : 0);
            for (int x=-1; x<=1; x++) for (int y=-1; y<=1; y++) {
                if (x==0 && y==0) continue;
                int edges = (x<0 ? Edges.LEFT : x>0 ? Edges.RIGHT : 0) |
                    (y<0 ? Edges.BOTTOM : y>0 ? Edges.TOP : 0);
                for (double offset : new double[]{-.005, 0, .02}) {
                    var h = hit(p,x*(1+offset),y*((y>0?top:1)+offset),false);
                    check(h.getRegion()==Region.EDGE && h.getEdges()==edges);
                }
                var scale = new PanelScale(p,edges);
                scale.apply(x*.5,y*.5);
                check(p.getWidth()==2.5f && p.getX()==x*.25 && p.getY()==100+y*.25);
                scale.apply(0,0);
                check(p.getWidth()==2 && p.getX()==0 && p.getY()==100);
            }
            check(hit(p,0,0,false).getRegion()==Region.CONTENT);
            check(hit(p,1.3,1.4,true).getRegion()==Region.CONTENT);
            check(hit(p,1.3,1.4,false)==null);
            if (framed) {
                check(hit(p,0,1.055,false).getRegion()==Region.TITLE);
                for (int i=0;i<3;i++) {
                    var b = chrome.button(i);
                    var h = hit(p,b.getFirst(),b.getSecond(),false);
                    check(h.getRegion()==Region.BUTTON && h.getButton()==i);
                }
            }
            p.setRoll(90);
            new PanelScale(p,Edges.RIGHT).apply(1,0);
            check(Math.abs(p.getX())<1e-5 && Math.abs(p.getY()-100.5)<1e-5);
        }
        System.out.println("Framed and frameless sides, corners, anchoring, roll, buttons and content drag passed");
    }
}
