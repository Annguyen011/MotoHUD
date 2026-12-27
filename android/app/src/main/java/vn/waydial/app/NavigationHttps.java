package vn.waydial.app;

import java.io.IOException;
import java.net.URL;
import java.security.GeneralSecurityException;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import org.conscrypt.Conscrypt;

/** Alternate TLS engine for navigation. Never replace the global provider or hostname verifier. */
final class NavigationHttps {
    private static final class Alternate {
        static final SSLSocketFactory FACTORY=create();
        private static SSLSocketFactory create() {
            try {
                SSLContext context=SSLContext.getInstance("TLS",Conscrypt.newProvider());
                // Null managers select Android's default trust policy, including app network config.
                context.init(null,null,null);
                return context.getSocketFactory();
            } catch (GeneralSecurityException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    static HttpsURLConnection open(URL url,boolean useAlternate) throws IOException {
        if (!"https".equals(url.getProtocol())) throw new IOException("HTTPS required");
        HttpsURLConnection conn=(HttpsURLConnection)url.openConnection();
        if(useAlternate && Alternate.FACTORY!=null)conn.setSSLSocketFactory(Alternate.FACTORY);
        return conn;
    }
    static boolean available(){return Alternate.FACTORY!=null;}
}
