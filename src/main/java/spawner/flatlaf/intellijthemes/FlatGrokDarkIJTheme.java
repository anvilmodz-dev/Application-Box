package spawner.flatlaf.intellijthemes;

import com.formdev.flatlaf.IntelliJTheme;

public class FlatGrokDarkIJTheme
    extends IntelliJTheme.ThemeLaf
{
    public static final String NAME = "Grok Dark";

    public static boolean setup() {
        try {
            return setup( new FlatGrokDarkIJTheme() );
        } catch( RuntimeException ex ) {
            return false;
        }
    }

    public static void installLafInfo() {
        installLafInfo( NAME, FlatGrokDarkIJTheme.class );
    }

    public FlatGrokDarkIJTheme() {
        super( Utils.loadTheme( "grok_dark.theme.json" ) );
    }

    @Override
    public String getName() {
        return NAME;
    }
}
