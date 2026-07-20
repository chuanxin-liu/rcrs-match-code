package meteor.rescue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import meteor.task.CxTask;
import rescuecore2.worldmodel.EntityID;

/**
 * Coordinates the transport-ready phase between ambulances in one team JVM.
 *
 * <p>Per-agent observations arrive at different times. A ready civilian seen
 * by one ambulance is therefore remembered briefly for the whole team. While
 * at least one such civilian exists, buried pre-positioning tasks are removed
 * so that a stale observer cannot keep waiting while a loadable civilian loses
 * HP.</p>
 */
final class CxTransportTaskPlanner {

  private static final int READY_MEMORY_CYCLES = 8;
  private static final int HANDLED_SUPPRESSION_CYCLES = 12;
  private static final Map<EntityID, Integer> READY_SEEN =
      new ConcurrentHashMap<>();
  private static final Map<EntityID, Integer> HANDLED_UNTIL =
      new ConcurrentHashMap<>();

  private CxTransportTaskPlanner() {}

  static Set<EntityID> teamReadyTargets(
      Set<EntityID> locallyReady, int time) {
    int oldestUsefulTime = time - READY_MEMORY_CYCLES;
    READY_SEEN.entrySet().removeIf(
        entry -> entry.getValue() < oldestUsefulTime);
    HANDLED_UNTIL.entrySet().removeIf(
        entry -> entry.getValue() < time);

    for (EntityID target : locallyReady) {
      if (HANDLED_UNTIL.getOrDefault(target, -1) < time) {
        READY_SEEN.put(target, time);
      }
    }
    return Set.copyOf(READY_SEEN.keySet());
  }

  static void markHandled(EntityID target, int time) {
    if (target == null) {
      return;
    }
    READY_SEEN.remove(target);
    HANDLED_UNTIL.put(
        target, time + HANDLED_SUPPRESSION_CYCLES);
  }

  static List<CxTask> prioritizeReadyTasks(
      List<CxTask> tasks, Set<EntityID> readyTargets,
      int time) {
    return tasks.stream()
        .filter(task -> !isHandled(task.target(), time))
        .filter(task -> readyTargets.isEmpty()
            || readyTargets.contains(task.target()))
        .collect(Collectors.toList());
  }

  private static boolean isHandled(
      EntityID target, int time) {
    return HANDLED_UNTIL.getOrDefault(target, -1) >= time;
  }

  static void clearForTest() {
    READY_SEEN.clear();
    HANDLED_UNTIL.clear();
  }
}
