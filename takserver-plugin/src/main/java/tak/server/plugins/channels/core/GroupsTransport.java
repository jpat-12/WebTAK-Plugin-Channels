package tak.server.plugins.channels.core;

/** Sends one request to TAK Server's Marti API as a user, authenticated by their cert. */
public interface GroupsTransport {

    record HttpResult(int status, String body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    /**
     * @param pathAndQuery for example {@code /Marti/api/groups/all?useCache=true}
     * @param jsonBody     request body, or null for none
     */
    HttpResult send(UserCredential cred, String method, String pathAndQuery, String jsonBody) throws BrokerException;
}
