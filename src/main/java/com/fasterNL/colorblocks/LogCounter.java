package com.fasterNL.colorblocks;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/** For /cb info, /cb reload starts the count again */
final class LogCounter extends Handler {

    private final AtomicInteger warnings = new AtomicInteger();
    private final AtomicInteger errors = new AtomicInteger();
    private volatile boolean reloaded;

    @Override
    public void publish(LogRecord record) {
        int level = record.getLevel().intValue();
        if (level >= Level.SEVERE.intValue()) {
            errors.incrementAndGet();
        } else if (level >= Level.WARNING.intValue()) {
            warnings.incrementAndGet();
        }
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
    }

    void restart() {
        warnings.set(0);
        errors.set(0);
        reloaded = true;
    }

    int warnings() {
        return warnings.get();
    }

    int errors() {
        return errors.get();
    }

    String since() {
        return reloaded ? "since the last reload" : "since the start";
    }
}
