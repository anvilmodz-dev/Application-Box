package genesys.anvil_logic.activities;

import genesys.dependencies.ensure_my_tools_exist;
import spawner.app_theme;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;

import static genesys.constants.DISCORD_URL;
import static genesys.constants.SOURCE_URL;

/**
 * Credits view: a clean card wall of every open-source project KIT is
 * built on (tools and libraries), each with its licence, home page and an
 * OPEN button. Logos are resolved from Resources/ui/logos/ when present;
 * otherwise a tidy lettered avatar is painted in the theme accent.
 */
public class credits_activity {

    private static final Object[][] TOOLS = {
            // name, category, licence, url, description, logo-slug
            {"Apktool", "APK toolchain", "Apache-2.0", "https://apktool.org",
                    "Decodes and rebuilds Android APK resources and smali.", "apktool"},
            {"Apksigner", "APK toolchain", "Apache-2.0", "https://developer.android.com/tools/apksigner",
                    "Signs and verifies APK signatures with v1-v4 schemes.", "apksigner"},
            {"AAPT2", "APK toolchain", "Apache-2.0", "https://developer.android.com/studio",
                    "Android asset packaging tool used for badging and resource checks.", "aapt2"},
            {"Zipalign", "APK toolchain", "Apache-2.0", "https://developer.android.com/studio",
                    "Aligns APK entries to 4-byte boundaries for load speed.", "zipalign"},
            {"APKEditor", "APK toolchain", "Apache-2.0", "https://github.com/REAndroid/APKEditor",
                    "Merges split APKs and injects resources without full rebuilds.", "apkeditor"},
            {"Smali / Baksmali", "APK toolchain", "BSD-3-Clause", "https://github.com/google/smali",
                    "Dalvik assembler and disassembler used by the smali pipeline.", "smali"},
            {"adb", "Device", "Apache-2.0", "https://developer.android.com/tools/adb",
                    "Android Debug Bridge for devices, shell, push/pull and install.", "adb"},
            {"scrcpy", "Device", "Apache-2.0", "https://github.com/Genymobile/scrcpy",
                    "Low-latency USB/TCP screen mirroring and control.", "scrcpy"},
            {"DDMLib", "Device", "Apache-2.0", "https://android.googlesource.com/platform/tools/base/",
                    "Android device bridge library behind the ADB panels.", "ddmlib"},
            {"FFmpeg", "Media", "LGPL-2.1 / GPL-2.0", "https://ffmpeg.org",
                    "Audio/video conversion, mastering and loudness analysis.", "ffmpeg"},
            {"yt-dlp", "Media", "Unlicense", "https://github.com/yt-dlp/yt-dlp",
                    "Media downloader used by the YouTube and Instagram panels.", "ytdlp"},
            {"apkeep", "Downloaders", "MIT / Apache-2.0", "https://github.com/EFForg/apkeep",
                    "Downloads APKs and split bundles from multiple sources.", "apkeep"},
            {"7-Zip", "Compression", "LGPL-2.1", "https://7-zip.org",
                    "Archive extraction for XAPK/APKM bundles.", "7zip"},
            {"Frida", "Instrumentation", "wxWindows Library Licence", "https://frida.re",
                    "Dynamic instrumentation toolkit for runtime hooking.", "frida"},
            {"Il2CppDumper", "Reverse engineering", "MIT", "https://github.com/Perfare/Il2CppDumper",
                    "Extracts IL2CPP metadata and symbols from Unity binaries.", "il2cpp"},
            {"dnSpy", "Reverse engineering", "GPL-3.0", "https://github.com/dnSpyEx/dnSpy",
                    ".NET assembly decompiler and debugger.", "dnspy"},
            {"OpenSSL", "Cryptography", "Apache-2.0", "https://www.openssl.org",
                    "Cryptography toolkit used by the encryption panels.", "openssl"},
            {"aircrack-ng", "Wireless security", "GPL-2.0", "https://www.aircrack-ng.org",
                    "802.11 auditing suite used by the WiFi panel.", "aircrack"},
            {"hashcat", "Wireless security", "MIT", "https://hashcat.net",
                    "GPU-accelerated hash cracking (WPA modes 2500/16800).", "hashcat"},
            {"hcxdumptool", "Wireless security", "MIT", "https://github.com/ZerBea/hcxdumptool",
                    "PMKID capture utility (Linux runtime).", "hcxdumptool"},
            {"FlatLaf", "UI toolkit", "Apache-2.0", "https://github.com/JFormDesigner/FlatLaf",
                    "Modern flat look and feel and theme engine.", "flatlaf"},
            {"JavaFX", "UI toolkit", "GPL-2.0 + Classpath Exception", "https://openjfx.io",
                    "Media playback and rendering runtime.", "javafx"},
            {"Gson", "Libraries", "Apache-2.0", "https://github.com/google/gson",
                    "JSON serialization for providers and settings.", "gson"},
            {"Jackson", "Libraries", "Apache-2.0", "https://github.com/FasterXML/jackson",
                    "High-performance JSON processing.", "jackson"},
            {"OkHttp", "Libraries", "Apache-2.0", "https://square.github.io/okhttp/",
                    "HTTP client used by the networking layer.", "okhttp"},
            {"Zip4j", "Libraries", "Apache-2.0", "https://github.com/srikanth-lingala/zip4j",
                    "ZIP handling with AES support.", "zip4j"},
            {"Zstd-JNI", "Libraries", "Apache-2.0", "https://github.com/luben/zstd-jni",
                    "Zstandard compression bindings.", "zstd"},
            {"ZXing", "Libraries", "Apache-2.0", "https://github.com/zxing/zxing",
                    "QR code generation for wireless ADB pairing.", "zxing"},
            {"JLayer", "Libraries", "LGPL-2.1", "http://www.javazoom.net/javalayer/javalayer.html",
                    "MP3 playback for UI sound effects.", "jlayer"},
            {"apk-parser", "Libraries", "Apache-2.0", "https://github.com/donglui/apk-parser",
                    "Reads APK metadata without the Android SDK.", "apkparser"},
            {"google-java-format", "Libraries", "Apache-2.0", "https://github.com/google/google-java-format",
                    "Java source formatting used by the editor helpers.", "gjf"},
            {"JUnit 5", "Libraries", "EPL-2.0", "https://junit.org",
                    "Test framework configured for the build.", "junit"},
    };

    public static JComponent build_panel() {
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setOpaque(false);
        root.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        root.add(buildHeader(), BorderLayout.NORTH);

        JPanel grid = new JPanel(new GridLayout(0, 2, 12, 12));
        grid.setOpaque(false);
        for (Object[] t : TOOLS) {
            grid.add(buildCard((String) t[0], (String) t[1], (String) t[2],
                    (String) t[3], (String) t[4], (String) t[5]));
        }

        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.add(grid, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(wrap);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        root.add(sp, BorderLayout.CENTER);

        JLabel footer = new JLabel("KIT is free and open source. Every project above is credited to its authors.");
        footer.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        footer.setForeground(app_theme.muted());
        footer.setBorder(BorderFactory.createEmptyBorder(4, 2, 0, 0));
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private static JComponent buildHeader() {
        JPanel header = app_theme.glassPanel();
        header.setLayout(new BorderLayout(10, 6));

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("Credits & Open Source");
        title.setFont(new Font("Segoe UI", Font.BOLD, 20));
        title.setForeground(app_theme.text());
        JLabel sub = new JLabel("KIT stands on the shoulders of these projects. Support their authors.");
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        sub.setForeground(app_theme.muted());
        text.add(title);
        text.add(Box.createVerticalStrut(2));
        text.add(sub);
        header.add(text, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        JButton discord = app_theme.primaryButton("Join Discord");
        discord.addActionListener(e -> genesys.tools.utility_tools.open_in_browser(DISCORD_URL));
        JButton source = app_theme.outlineButton("Source Code");
        source.addActionListener(e -> genesys.tools.utility_tools.open_in_browser(SOURCE_URL));
        actions.add(discord);
        actions.add(source);
        header.add(actions, BorderLayout.EAST);
        return header;
    }

    private static JComponent buildCard(String name, String category, String licence,
                                        String url, String description, String slug) {
        app_theme.RoundedCard card = new app_theme.RoundedCard(14, app_theme.cardBg(), app_theme.accentBorder());
        card.setLayout(new BorderLayout(10, 6));

        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.setOpaque(false);
        head.add(logo(name, slug), BorderLayout.WEST);

        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        JLabel title = new JLabel(name);
        title.setFont(new Font("Segoe UI", Font.BOLD, 14));
        title.setForeground(app_theme.text());
        JLabel meta = new JLabel(category + "  |  " + licence);
        meta.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        meta.setForeground(app_theme.muted());
        names.add(title);
        names.add(meta);
        head.add(names, BorderLayout.CENTER);
        card.add(head, BorderLayout.NORTH);

        JLabel desc = new JLabel("<html><body style='width:260px'>" + escape(description) + "</body></html>");
        desc.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        desc.setForeground(app_theme.text());
        card.add(desc, BorderLayout.CENTER);

        JPanel foot = new JPanel(new BorderLayout(6, 0));
        foot.setOpaque(false);
        JLabel link = new JLabel(url);
        link.setFont(new Font("Consolas", Font.PLAIN, 10));
        link.setForeground(app_theme.brand2());
        link.setToolTipText(url);
        foot.add(link, BorderLayout.CENTER);
        JButton open = app_theme.miniButton("Open");
        open.addActionListener(e -> genesys.tools.utility_tools.open_in_browser(url));
        foot.add(open, BorderLayout.EAST);
        card.add(foot, BorderLayout.SOUTH);
        return card;
    }

    /** Resolves Resources/ui/logos/<slug>.(png|jpg) or paints a lettered avatar. */
    private static JComponent logo(String name, String slug) {
        BufferedImage img = loadLogo(slug);
        if (img != null) {
            JLabel l = new JLabel(new ImageIcon(img.getScaledInstance(38, 38, Image.SCALE_SMOOTH)));
            l.setPreferredSize(new Dimension(38, 38));
            return l;
        }
        return new LetterAvatar(name, 38);
    }

    private static BufferedImage loadLogo(String slug) {
        try {
            String base = ensure_my_tools_exist.resourcesHome()
                    + "ui" + File.separator + "logos" + File.separator;
            String[] exts = {".png", ".jpg", ".jpeg"};
            for (String ext : exts) {
                File f = new File(base + slug + ext);
                if (f.isFile()) return ImageIO.read(f);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Small painted avatar: rounded accent tile with the project's initial. */
    public static class LetterAvatar extends JComponent {
        private final String initials;

        public LetterAvatar(String name, int size) {
            String[] parts = (name == null ? "?" : name).trim().split("\\s+");
            String s = parts.length > 1
                    ? ("" + parts[0].charAt(0) + parts[1].charAt(0))
                    : ("" + (name == null || name.isEmpty() ? '?' : name.charAt(0)));
            this.initials = s.toUpperCase();
            setPreferredSize(new Dimension(size, size));
            setMinimumSize(new Dimension(size, size));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int s = Math.min(getWidth(), getHeight());
            g2.setColor(app_theme.withAlpha(app_theme.accent(), 46));
            g2.fill(new RoundRectangle2D.Float(0, 0, s, s, 10, 10));
            g2.setColor(app_theme.accentBorder());
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, s - 1, s - 1, 10, 10));
            g2.setColor(app_theme.brand());
            g2.setFont(new Font("Segoe UI", Font.BOLD, Math.max(11, s / 3)));
            FontMetrics fm = g2.getFontMetrics();
            int x = (s - fm.stringWidth(initials)) / 2;
            int y = (s - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(initials, x, y);
            g2.dispose();
        }
    }
}
