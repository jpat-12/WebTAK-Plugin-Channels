// Compile-only stand-in for the TAK Server Plugin SDK type of the same name. Only the
// members this plugin uses are declared. Never packaged; TAK Server supplies the real one.
package tak.server.plugins;

public class ReservedConfigurationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ReservedConfigurationException(String keyword) {
        super(keyword);
    }
}
