package spawner.buttonry;

import spawner.app_theme;

import java.awt.*;

import javax.swing.*;

public final class gritty_press {

    private gritty_press() {}

    /**
     * Create an accent-outline button with the standard outline style:
     * translucent fill, 2px accent border, accent text.
     */
    public static JButton grittyOutlineButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setMargin(new Insets(app_theme.SPACE_6, app_theme.SPACE_16, app_theme.SPACE_6, app_theme.SPACE_16));
        Color ac = app_theme.accent();
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
                "arc: 10; borderWidth: 2; borderColor: $Component.accentColor; foreground: $Component.accentColor; focusWidth: 0; background: null;");
        b.setFocusPainted(false);
        return b;
    }
}
