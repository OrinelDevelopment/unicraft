import com.orinel.unicraft.client.PanelUploads;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;

class UploadTest {
    static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type}, handler));
    }
    public static void main(String[] args) {
        var complete = new ArrayList<Boolean>();
        var memory = new ArrayList<ByteBuffer>();
        var encoder = stub(CommandEncoder.class, (p, m, a) -> {
            if (m.getName().equals("copyBufferToTexture")) return null;
            if (!m.getName().equals("createFence")) throw new AssertionError(m);
            int i = complete.size();
            complete.add(false);
            return stub(GpuFence.class, (f, method, params) ->
                method.getName().equals("awaitCompletion") ? complete.get(i) : null);
        });
        var device = stub(GpuDevice.class, (p, m, a) -> {
            if (m.getName().equals("createCommandEncoder")) return encoder;
            if (!m.getName().equals("createBuffer")) throw new AssertionError(m);
            var data = ByteBuffer.allocate(Math.toIntExact((long)a[2]));
            memory.add(data);
            return stub(GpuBuffer.class, (b, method, params) -> {
                var slice = new GpuBufferSlice((GpuBuffer)b, 0, data.capacity());
                return switch (method.getName()) {
                    case "map" -> new GpuBufferSlice.MappedView(slice,data.clear(),()->{});
                    case "slice" -> slice;
                    case "close" -> null;
                    default -> throw new AssertionError(method);
                };
            });
        });
        var texture = stub(GpuTexture.class,(p,m,a)->null);
        var bytes = ByteBuffer.allocate(4096000);
        var ring = new PanelUploads(device, bytes.capacity());
        for (int i=0;i<80;i++) {
            if (i>=2) {
                if (ring.available()) throw new AssertionError("in-flight slot reused");
                complete.set(i-2,true);
            }
            if (!ring.available()) throw new AssertionError("fence not recycled");
            ring.upload(bytes.clear().putInt(0,i),texture,1280,800);
            if (memory.get(i%2).getInt(0)!=i) throw new AssertionError();
        }
        if (memory.size()!=2) throw new AssertionError();
        complete.replaceAll(v -> true);
        ring.close();
        System.out.println("80 frame uploads, two fenced buffers");
    }
}
