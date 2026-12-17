// Compile-only stand-in for the TAK Server Plugin SDK type of the same name. Only the
// members this plugin uses are declared. Never packaged; TAK Server supplies the real one.
package tak.server.plugins;

public interface PluginCoreConfigApi {

    class Tls {
        private final String truststore;
        private final String truststoreFile;
        private final String truststorePass;

        public Tls(String truststore, String truststoreFile, String truststorePass) {
            this.truststore = truststore;
            this.truststoreFile = truststoreFile;
            this.truststorePass = truststorePass;
        }

        public String getTruststore() { return truststore; }
        public String getTruststoreFile() { return truststoreFile; }
        public String getTruststorePass() { return truststorePass; }
    }

    class Security {
        private final Tls tls;

        public Security(Tls tls) { this.tls = tls; }

        public Tls getTls() { return tls; }
    }

    Security getSecurity() throws Exception;
}
