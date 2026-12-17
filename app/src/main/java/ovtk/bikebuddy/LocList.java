package ovtk.bikebuddy;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * The system setting that names the apps getting location at full rate in background: one line
 * of packages with commas between. It is shared, others write to it too, so drive mode takes
 * out only what it put in. Plain text work, no Android in here; {@link DriveMode} reads and writes.
 */
final class LocList {
    private LocList() { }

    /** The entries in their order, each once. "null" is how the shell prints a missing setting. */
    static Set<String> parse(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null) return out;
        for (String t : raw.split(",")) {
            t = t.trim();
            // Goes back through a root shell: let nothing but name characters by.
            if (t.matches("[A-Za-z0-9_.]+") && !t.equals("null")) out.add(t);
        }
        return out;
    }

    /**
     * Which entries are drive mode's to take out again.
     *
     * @param prior  what an earlier run recorded and never took out; empty when nothing
     * @param before the list as it was before drive mode added to it
     * @param wanted what drive mode adds, this app ({@code self}) among it
     * @param always entries that stay whatever happens
     */
    static Set<String> owned(Collection<String> prior, Set<String> before, Collection<String> wanted,
                             Collection<String> always, String self) {
        Set<String> own = new TreeSet<>(prior);
        // Only drive mode lists this app. Found there with no record of it, a run that lost its
        // record left its entries behind: they are all ours, not somebody else's.
        boolean leftover = before.contains(self) && !own.contains(self);
        for (String q : wanted) if (leftover || !before.contains(q)) own.add(q);
        own.removeAll(always);
        return own;
    }

    /** The list {@code now} without {@code out} and with {@code in} added at the end. */
    static Set<String> change(Set<String> now, Collection<String> out, Collection<String> in) {
        Set<String> next = new LinkedHashSet<>(now);
        next.removeAll(out);
        next.addAll(in);
        return next;
    }
}
