package watch.pad;

import java.util.Collection;

/** Chooses which trusted device may be opened automatically; never guesses between several. */
final class HostChoice {
    private HostChoice() { }

    static String choose(String last, Collection<String> trusted) {
        if (trusted == null || trusted.isEmpty()) return null;
        if (last != null && !last.isEmpty() && trusted.contains(last)) return last;
        return trusted.size() == 1 ? trusted.iterator().next() : null;
    }
}
