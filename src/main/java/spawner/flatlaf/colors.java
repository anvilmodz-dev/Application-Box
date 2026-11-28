package spawner.flatlaf;

import javax.swing.*;

/**
 * Curated theme list offered in Settings.
 *
 * Only themes whose base surfaces/foregrounds are legible are listed; KIT
 * additionally contrast-corrects accent text at runtime (see app_theme) so
 * every entry stays readable even where a theme's accent is close to its
 * background. Dark themes first, then light themes.
 */
public class colors {

    public static final UIManager.LookAndFeelInfo[] flatlaf_themes = {

            // ---- dark ----
            new UIManager.LookAndFeelInfo("Grok Dark",          "spawner.flatlaf.intellijthemes.FlatGrokDarkIJTheme"),
            new UIManager.LookAndFeelInfo("One Dark",           "spawner.flatlaf.intellijthemes.FlatOneDarkIJTheme"),
            new UIManager.LookAndFeelInfo("Nord",               "spawner.flatlaf.intellijthemes.FlatNordIJTheme"),
            new UIManager.LookAndFeelInfo("Vuesion",            "spawner.flatlaf.intellijthemes.FlatVuesionIJTheme"),
            new UIManager.LookAndFeelInfo("Dark Purple",        "spawner.flatlaf.intellijthemes.FlatDarkPurpleIJTheme"),
            new UIManager.LookAndFeelInfo("Solarized Dark",     "spawner.flatlaf.intellijthemes.FlatSolarizedDarkIJTheme"),
            new UIManager.LookAndFeelInfo("Hiberbee Dark",      "spawner.flatlaf.intellijthemes.FlatHiberbeeDarkIJTheme"),
            new UIManager.LookAndFeelInfo("Material Dark",      "spawner.flatlaf.intellijthemes.FlatMaterialDesignDarkIJTheme"),
            new UIManager.LookAndFeelInfo("Carbon",             "spawner.flatlaf.intellijthemes.FlatCarbonIJTheme"),
            new UIManager.LookAndFeelInfo("Cobalt 2",           "spawner.flatlaf.intellijthemes.FlatCobalt2IJTheme"),
            new UIManager.LookAndFeelInfo("Dracula",            "spawner.flatlaf.intellijthemes.FlatDraculaIJTheme"),
            new UIManager.LookAndFeelInfo("Monokai Pro",        "spawner.flatlaf.intellijthemes.FlatMonokaiProIJTheme"),
            new UIManager.LookAndFeelInfo("High Contrast",      "spawner.flatlaf.intellijthemes.FlatHighContrastIJTheme"),

            // ---- light ----
            new UIManager.LookAndFeelInfo("Light Flat",         "spawner.flatlaf.intellijthemes.FlatLightFlatIJTheme"),
            new UIManager.LookAndFeelInfo("Solarized Light",    "spawner.flatlaf.intellijthemes.FlatSolarizedLightIJTheme"),
            new UIManager.LookAndFeelInfo("Cyan Light",         "spawner.flatlaf.intellijthemes.FlatCyanLightIJTheme"),
            new UIManager.LookAndFeelInfo("Arc",                "spawner.flatlaf.intellijthemes.FlatArcIJTheme"),
            new UIManager.LookAndFeelInfo("Arc Orange",         "spawner.flatlaf.intellijthemes.FlatArcOrangeIJTheme"),
            new UIManager.LookAndFeelInfo("Gray",               "spawner.flatlaf.intellijthemes.FlatGrayIJTheme")
    };

}
