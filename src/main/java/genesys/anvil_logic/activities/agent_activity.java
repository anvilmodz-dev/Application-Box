package genesys.anvil_logic.activities;

import spawner.app_theme;

import genesys.anvil_logic.agent.owlcat_interface;

import javax.swing.*;
import java.awt.*;

/**
 * Agent view: full-screen OwlCat Agent workspace shown from the pinned toolbar.
 * Replaces the panels area while the toolbar stays visible (like the About section).
 */
public class agent_activity {

    public static JComponent build_panel() {
        return buildBody();
    }

    private static JComponent buildBody() {
        JPanel body = app_theme.glassCard();
        body.setLayout(new BorderLayout());
        body.add(owlcat_interface.build_panel(), BorderLayout.CENTER);
        return body;
    }
}
