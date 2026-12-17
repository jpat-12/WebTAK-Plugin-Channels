package tak.server.plugins.channels.core;

/** A request the broker refuses. The message is safe to show to the WebTAK user. */
public class BrokerException extends Exception {
    private static final long serialVersionUID = 1L;

    public BrokerException(String message) {
        super(message);
    }

    public BrokerException(String message, Throwable cause) {
        super(message, cause);
    }
}
