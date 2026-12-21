package com.parallel.computing;

import java.io.PrintStream;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Minimal dependency-free logger.
 *
 * <p>Output goes to stderr by default so that stdout stays clean for data. The level is read once at
 * class-load from the system property {@code parallel.computing.log.level} or the environment variable
 * {@code PARALLEL_COMPUTING_LOG_LEVEL}; {@link #setLevel(Level)} overrides it at runtime. Unknown values fall
 * back to {@link Level#INFO}.
 *
 * <pre>
 * java -Dparallel.computing.log.level=trace -cp target/classes dp2dag.Bench
 * PARALLEL_COMPUTING_LOG_LEVEL=trace mvn -q exec:java
 * </pre>
 */
public final class Log {

    /** Ordered by severity; {@link #OFF} disables everything. */
    public enum Level { TRACE, DEBUG, INFO, WARN, ERROR, OFF }

    private static final String LEVEL_PROPERTY = "parallel.computing.log.level";
    private static final String LEVEL_ENV = "PARALLEL_COMPUTING_LOG_LEVEL";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private static volatile Level level = initialLevel();
    private static volatile PrintStream out = System.err;

    private Log() {}

    private static Level initialLevel() {
        String raw = System.getProperty(LEVEL_PROPERTY);
        if (raw == null || raw.isBlank()) raw = System.getenv(LEVEL_ENV);
        return parse(raw);
    }

    /** Parses a level name; returns {@link Level#INFO} for null or unrecognised input. */
    public static Level parse(String raw) {
        if (raw == null) return Level.INFO;
        switch (raw.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "TRACE": case "FINEST": return Level.TRACE;
            case "DEBUG": case "FINE": return Level.DEBUG;
            case "INFO": return Level.INFO;
            case "WARN": case "WARNING": return Level.WARN;
            case "ERROR": case "SEVERE": return Level.ERROR;
            case "OFF": case "NONE": return Level.OFF;
            default: return Level.INFO;
        }
    }

    public static Level getLevel() { return level; }

    public static void setLevel(Level newLevel) {
        if (newLevel == null) throw new IllegalArgumentException("level must not be null");
        level = newLevel;
    }

    /** Redirects output; useful for tests. Passing null restores stderr. */
    public static void setStream(PrintStream stream) {
        out = (stream == null) ? System.err : stream;
    }

    public static boolean isEnabled(Level l) {
        return l.ordinal() >= level.ordinal() && level != Level.OFF;
    }

    /** Emits one line; internal, use a {@link Logger}. */
    static void emit(Level l, String name, String message) {
        PrintStream s = out;
        s.println(STAMP.format(LocalTime.now()) + " " + l + " " + name + " - " + message);
    }

    /** A named handle on the shared level and stream. Cheap to hold in a static field. */
    public static Logger of(Class<?> owner) {
        return new Logger(owner.getSimpleName());
    }

    public static final class Logger {
        private final String name;

        private Logger(String name) { this.name = name; }

        public String name() { return name; }

        public boolean isTraceEnabled() { return isEnabled(Level.TRACE); }
        public boolean isDebugEnabled() { return isEnabled(Level.DEBUG); }
        public boolean isInfoEnabled() { return isEnabled(Level.INFO); }

        public void trace(String msg) { log(Level.TRACE, msg, null); }
        public void trace(String fmt, Object... args) { log(Level.TRACE, fmt, args); }
        public void debug(String msg) { log(Level.DEBUG, msg, null); }
        public void debug(String fmt, Object... args) { log(Level.DEBUG, fmt, args); }
        public void info(String msg) { log(Level.INFO, msg, null); }
        public void info(String fmt, Object... args) { log(Level.INFO, fmt, args); }
        public void warn(String msg) { log(Level.WARN, msg, null); }
        public void warn(String fmt, Object... args) { log(Level.WARN, fmt, args); }
        public void error(String msg) { log(Level.ERROR, msg, null); }
        public void error(String fmt, Object... args) { log(Level.ERROR, fmt, args); }

        private void log(Level l, String fmt, Object[] args) {
            if (!isEnabled(l)) return;           // formatting cost paid only when enabled
            String message = (args == null || args.length == 0) ? fmt : String.format(fmt, args);
            emit(l, name, message);
        }
    }
}
