package meteor.task;

/**
 * Pure scoring helpers. Keeping these functions independent of ADF makes the
 * ranking behaviour easy to test and tune from replay data.
 */
public final class CxTaskUtility {

  private static final int NO_DAMAGE_LIFETIME = 10000;

  private CxTaskUtility() {}

  public static int deathCycles(int hp, int damage) {
    if (hp <= 0) {
      return 0;
    }
    if (damage <= 0) {
      return NO_DAMAGE_LIFETIME;
    }
    return Math.max(1, (hp + damage - 1) / damage);
  }

  public static int requiredRescuers(
      int buriedness, int deathCycles, int travelCycles) {
    if (buriedness <= 0) {
      return 1;
    }
    int workableCycles = Math.max(1, deathCycles - travelCycles - 3);
    int required = (buriedness + workableCycles - 1) / workableCycles;
    // The simulator removes one buriedness point per accepted fire-brigade
    // rescue action.  Capping this at four made urgent deep burials
    // artificially impossible even when more firefighters were available.
    return Math.max(1, required);
  }

  /**
   * Approximates the score gain from keeping a civilian alive with useful HP.
   */
  public static double civilianPriority(
      int hp, int damage, int buriedness, int travelCycles,
      boolean transportPhase) {
    if (hp <= 0) {
      return Double.NEGATIVE_INFINITY;
    }
    int life = deathCycles(hp, damage);
    // An ambulance assigned before extraction must account for the remaining
    // digging delay as well as load/transport/unload overhead.
    int work = transportPhase
        ? 3 + Math.max(0, buriedness)
        : Math.max(1, buriedness);
    int finish = Math.max(0, travelCycles) + work;
    int expectedHp = damage <= 0 ? hp : Math.max(0, hp - damage * finish);
    int slack = life - finish;

    double aliveValue = expectedHp > 0 ? 1_000_000.0 : 80_000.0;
    double hpValue = expectedHp * 25.0;
    // Survival dominates the RSL21 score. A feasible civilian with only a few
    // dozen cycles left must outrank a healthier equivalent even though the
    // latter has more expected HP.
    double urgency = damage > 0
        ? 600_000.0 * Math.min(1.0, 60.0 / Math.max(1, life))
        : 0.0;
    double efficiency = 250_000.0 / Math.max(1, finish);
    double feasibility = slack >= 0 ? 1.0
        : Math.max(0.01, 1.0 / (1.0 - slack));
    return (aliveValue + hpValue + urgency + efficiency) * feasibility;
  }
}
