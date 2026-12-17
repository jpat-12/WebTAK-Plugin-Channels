// Compile-only stand-in for the TAK Server Plugin SDK type of the same name. Only the
// members this plugin uses are declared. Never packaged; TAK Server supplies the real one.
package tak.server.plugins;

public interface PluginLifecycle extends PluginDataApi {
    void start();
    void stop();
}
