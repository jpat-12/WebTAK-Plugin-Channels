// Compile-only stand-in for the TAK Server Plugin SDK type of the same name. Only the
// members this plugin uses are declared. Never packaged; TAK Server supplies the real one.
package tak.server.plugins;

import java.util.Map;

public interface PluginDataApi {
    default PluginResponse onSubmitDataWithResult(Map<String, String> allRequestParams, String data, String contentType) {
        return null;
    }
}
