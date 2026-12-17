// Compile-only stand-in for the TAK Server Plugin SDK type of the same name. Only the
// members this plugin uses are declared. Never packaged; TAK Server supplies the real one.
package tak.server.plugins;

public class PluginResponse {
    private String data;
    private String contentType;

    public PluginResponse() { }

    public PluginResponse(String data, String contentType) {
        this.data = data;
        this.contentType = contentType;
    }

    public String getData() { return data; }
    public String getContentType() { return contentType; }
}
