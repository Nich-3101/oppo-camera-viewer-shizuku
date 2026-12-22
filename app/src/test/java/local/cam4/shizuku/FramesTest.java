package local.cam4.shizuku;
import static org.junit.Assert.*;
import java.nio.*;
import org.junit.Test;

public class FramesTest {
    @Test public void raw10And16() {
        ByteBuffer d = ByteBuffer.wrap(new byte[]{(byte)0xFF, 0, (byte)0x80, 0x40, (byte)0b00000011});
        Frames f = Frames.gray(d, 5, 10, 4, 1, 960);
        assertEquals(0xFFFFFFFF, f.px[0]); assertEquals(0xFF000000, f.px[1]); assertEquals(0xFF7F7F7F, f.px[2]);
        ByteBuffer s = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN); s.putShort(0,(short)0).putShort(2,(short)-1);
        assertEquals(0xFFFFFFFF, Frames.gray(s, 8, 16, 4, 1, 960).px[1]);
    }
    @Test public void step() { assertEquals(2, Frames.step(1600,1200,960)); assertEquals(6, Frames.step(4096,3072,960)); assertEquals(1, Frames.step(640,480,960)); }
    @Test public void yuvLastRowShort() {
        int w=1600,h=1200;
        ByteBuffer y=ByteBuffer.allocate(w*h),u=ByteBuffer.allocate(w*h/2-1),v=ByteBuffer.allocate(w*h/2-1);
        java.util.Arrays.fill(y.array(),(byte)100); java.util.Arrays.fill(u.array(),(byte)128); java.util.Arrays.fill(v.array(),(byte)128);
        Frames f=Frames.yuv(y,w,1,u,v,w,2,w,h,960);
        assertEquals(800,f.w); assertEquals(0xFF646464,f.px[f.px.length-1]);
    }
}
