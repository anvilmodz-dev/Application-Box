package genesys.anvil_logic.auth;

import genesys.encryption.base_64_encoder;

import javax.swing.*;

import static genesys.constants.APP_NAME;

/**
 * Application access gate.
 *
 * Two accepted keys: the standard daily key and the community key. The
 * gate is a local convenience lock, not an account system.
 */
public class kit_access_code {

    public static String auth_key;

    public static boolean login_to_kit() {

        String dec_key = base_64_encoder.decode_bs64("NjU0MzIx");

        auth_key = kit_verification_code.showDialog(null);

        if (auth_key != null && auth_key.equalsIgnoreCase(dec_key)) {
            return true;
        }
        if (auth_key != null && auth_key.equalsIgnoreCase("133701")) {
            return true;
        }

        System.out.println("Key entry canceled or incorrect.");
        JOptionPane.showMessageDialog(null,
                "Verification failed or was cancelled. " + APP_NAME + " will exit.",
                "Cancelled", JOptionPane.WARNING_MESSAGE);
        System.exit(0);
        return false;
    }

}
