// Compile-only stand-in for the TAK Server Plugin SDK type of the same name. Only the
// members this plugin uses are declared. Never packaged; TAK Server supplies the real one.
package tak.server.plugins;

public class PluginConfiguration {
    public Object getProperty(String key) { return null; }
    public boolean containsProperty(String property) { return false; }
}
