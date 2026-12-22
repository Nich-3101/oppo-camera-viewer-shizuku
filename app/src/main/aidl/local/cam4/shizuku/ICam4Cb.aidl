package local.cam4.shizuku;
oneway interface ICam4Cb {
    void info(String id, String status);
    void frame(in byte[] jpeg);
}
