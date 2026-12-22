package local.cam4.shizuku;
import local.cam4.shizuku.ICam4Cb;
interface ICam4 {
    List<String> scan() = 1;
    void stream(String id, int fmtIndex, ICam4Cb cb) = 2;
    void stop() = 3;
    void destroy() = 16777114;
}
