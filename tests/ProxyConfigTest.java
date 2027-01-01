package com.dsh.novaproxy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;

public class ProxyConfigTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    private static String vmess(String json) {
        return "vmess://" + Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
    public static void main(String[] args) {
        Random random = new Random(7);
        for (int size=0; size<256; size++) {
            byte[] data = new byte[size];
            random.nextBytes(data);
            String standard = Base64.getEncoder().encodeToString(data);
            String urlSafe = Base64.getUrlEncoder().withoutPadding().encodeToString(data);
            check(Arrays.equals(data, ProxyConfig.decodeBase64(standard)));
            check(Arrays.equals(data, ProxyConfig.decodeBase64(urlSafe)));
            check(Arrays.equals(data, ProxyConfig.decodeBase64(" \n"+standard+" \r")));
        }
        for (String invalid : new String[]{"A","Zg===","Z=g","Zg!","Zg=","===="})
            check(ProxyConfig.decodeBase64(invalid).length == 0);
        check(ProxyConfig.parseNode("trojan://a+b@192.0.2.1:443").password.equals("a+b"));
        check(ProxyConfig.parseNode("trojan://a%2Bb@192.0.2.1:443").password.equals("a+b"));
        check(ProxyConfig.parseNode("ss://aes-128-gcm:a+b@192.0.2.1:443").password.equals("a+b"));
        check(!ProxyConfig.parseNode("trojan://@192.0.2.1:443").supported);
        check(!ProxyConfig.parseNode(vmess("{\"add\":\"example.org\",\"port\":65536,\"id\":\"demo\"}")).supported);
        check(!ProxyConfig.parseNode(vmess("{\"add\":\"example.org\",\"port\":443}")).supported);
        check(ProxyConfig.parseNode(vmess("{\"add\":\"example.org\",\"port\":443,\"id\":\"demo\"}")).supported);
    }
}
