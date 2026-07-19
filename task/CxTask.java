package meteor.task;

import rescuecore2.worldmodel.EntityID;

/**
 * A deterministic task description shared by all decentralised allocators.
 *
 * @param target entity that an action module should receive
 * @param location area used to estimate travel cost
 * @param utility score-aligned task value
 * @param slots number of agents that may work on the task concurrently
 */
public record CxTask(
    EntityID target, EntityID location, double utility, int slots) {

  public CxTask {
    if (target == null || location == null) {
      throw new IllegalArgumentException("Task target and location are required");
    }
    slots = Math.max(1, slots);
  }
}
