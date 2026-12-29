package com.jfile.desktop;

import java.awt.Image;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.imageio.ImageIO;

/**
 * 瑞士工业风图标：PNG 给托盘（Java 读不了 .ico），ICO 给桌面快捷方式。
 * 二进制以 Base64 文本形式内嵌在 JAR 里（icon/*.b64），运行时解码；
 * create-shortcut.bat 也能从 JAR 里提取同一份 .ico。
 */
public final class IconResources {

    private IconResources() {
    }

    public static byte[] icoBytes() throws IOException {
        return decode("/icon/jfile.ico.b64");
    }

    public static Image trayImage() throws IOException {
        byte[] png = decode("/icon/jfile.png.b64");
        Image image = ImageIO.read(new ByteArrayInputStream(png));
        if (image == null) {
            throw new IOException("托盘图标解码失败");
        }
        return image;
    }

    static byte[] decode(String resource) throws IOException {
        try (InputStream in = IconResources.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("图标资源缺失: " + resource);
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replaceAll("\\s", "");
            return Base64.getDecoder().decode(text);
        }
    }
}
