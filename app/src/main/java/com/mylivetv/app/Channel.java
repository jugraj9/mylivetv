package com.mylivetv.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One channel from the country list, with its streams and the guide entries we kept. */
final class Channel {
    String id;
    String name = "";
    String logo;
    int number;
    boolean working;
    boolean hasGuide;
    List<String> categories = Collections.emptyList();
    List<String> languages = Collections.emptyList();
    final List<Stream> streams = new ArrayList<>();
    List<Program> programs = Collections.emptyList();

    static final class Stream {
        String url;
        String userAgent;
        String referrer;
        boolean ok;
    }

    static final class Program {
        long start;
        long end;
        String title;
    }

    /** The programme on air at {@code t}, or null. */
    Program at(long t) {
        for (Program p : programs) {
            if (p.start <= t && t < p.end) return p;
        }
        return null;
    }

    /** The first programme starting after {@code t}, or null. */
    Program after(long t) {
        for (Program p : programs) {
            if (p.start > t) return p;
        }
        return null;
    }
}
