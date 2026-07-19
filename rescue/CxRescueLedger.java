package meteor.rescue;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import rescuecore2.standard.entities.Civilian;
import rescuecore2.worldmodel.EntityID;

/**
 * Process-local monotonic excavation progress shared by Meteor firefighters.
 *
 * <p>The server removes exactly one buriedness point for every accepted
 * fire-brigade rescue. Radio observations can remain stale after extraction,
 * which made V2 keep rescuing already-free civilians. The team launcher runs
 * platoon agents in one JVM, so recording issued rescue actions provides an
 * immediate, deterministic lower bound without consuming radio bandwidth.</p>
 */
public final class CxRescueLedger {

  private static final ConcurrentMap<Integer, Integer> REMAINING =
      new ConcurrentHashMap<>();

  private CxRescueLedger() {}

  public static int effectiveBuriedness(Civilian civilian) {
    int observed = civilian.isBuriednessDefined()
        ? Math.max(0, civilian.getBuriedness()) : 0;
    return REMAINING.merge(
        civilian.getID().getValue(), observed, Math::min);
  }

  public static void recordRescue(EntityID target) {
    if (target == null) {
      return;
    }
    REMAINING.computeIfPresent(
        target.getValue(), (id, value) -> Math.max(0, value - 1));
  }

  static void clearForTest() {
    REMAINING.clear();
  }
}
