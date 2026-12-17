package tak.server.plugins.channels.core;

/** One required subject field from TAK Server's /Marti/api/tls/config (for example O or OU). */
public record NameEntry(String name, String value) { }
