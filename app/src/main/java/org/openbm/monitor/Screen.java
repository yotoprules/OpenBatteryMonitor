package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

/** One full screen. build() fills MainActivity.body from scratch and may be called again at any time. */
abstract class Screen {
    final MainActivity a;
    int scroll;
    private int turn;

    Screen(MainActivity a) { this.a = a; }

    /** The tab this belongs to, when it is one of the five main screens. */
    int tab() { return -1; }
    abstract void build();
    /** Holds on to anything typed so far, before the views are thrown away. */
    void keep() {}
    void leave() {}
    /** A swipe sideways: 1 for the next, -1 for the one before. */
    boolean swipe(int by) { return false; }

    void state(Live s) {}
    void changed() {}
    /** It is now known which kind of monitor this battery has. */
    void identified(Device d) {}
    void found(Data.Found f) {}
    void history(String id) {}
    void crank(String id) {}
    void charge(String id, Proto.Charge c) {}

    boolean showing() { return a.now == this; }

    /** Fetches off the main thread, then shows; an older fetch never overwrites a newer one. */
    <T> void load(MainActivity.Job<T> job, Ui.Act<T> then) {
        final int mine = ++turn;
        a.load(job, r -> { if (showing() && mine == turn) then.on(r); });
    }
}
