package meteor.allocation;

import adf.core.agent.info.WorldInfo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import meteor.task.CxTask;
import rescuecore2.standard.entities.Human;
import rescuecore2.worldmodel.EntityID;

/**
 * Deterministic greedy allocation for agents that may not share a centre.
 *
 * <p>All agents that possess the same observations compute the same assignment.
 * V4 compares every available agent-task pair with a travel-adjusted bid, so a
 * slightly lower-value nearby rescue can beat a distant high-value rescue.
 * Entity IDs provide stable tie-breaking.</p>
 */
public final class CxAllocation {

  private CxAllocation() {}

  public static Map<EntityID, EntityID> assign(
      WorldInfo worldInfo, List<? extends Human> inputAgents,
      List<CxTask> inputTasks) {
    List<Human> agents = new ArrayList<>();
    for (Human agent : inputAgents) {
      if (agent.isPositionDefined()
          && (!agent.isHPDefined() || agent.getHP() > 0)
          && (!agent.isBuriednessDefined() || agent.getBuriedness() == 0)) {
        agents.add(agent);
      }
    }

    List<CxTask> tasks = new ArrayList<>(inputTasks);
    tasks.removeIf(task ->
        !Double.isFinite(task.utility()) || task.utility() <= 0.0);
    tasks.sort(Comparator.comparingInt(
        task -> task.target().getValue()));
    Map<EntityID, Integer> remainingSlots = new HashMap<>();
    for (CxTask task : tasks) {
      remainingSlots.merge(
          task.target(), task.slots(), Integer::sum);
    }

    Map<EntityID, EntityID> result = new HashMap<>();
    Set<EntityID> usedAgents = new HashSet<>();
    while (usedAgents.size() < agents.size()) {
      Human bestAgent = null;
      CxTask bestTask = null;
      double bestBid = Double.NEGATIVE_INFINITY;
      int bestDistance = Integer.MAX_VALUE;
      for (Human agent : agents) {
        if (usedAgents.contains(agent.getID())) {
          continue;
        }
        for (CxTask task : tasks) {
          if (remainingSlots.getOrDefault(task.target(), 0) <= 0) {
            continue;
          }
          int distance = safeDistance(
              worldInfo, agent.getPosition(), task.location());
          if (distance == Integer.MAX_VALUE) {
            continue;
          }
          int travelCycles = (distance + 29999) / 30000;
          double bid = travelAdjustedUtility(
              task.utility(), travelCycles);
          if (bid > bestBid
              || (Double.compare(bid, bestBid) == 0
                  && pairComesFirst(
                      distance, task, agent,
                      bestDistance, bestTask, bestAgent))) {
            bestBid = bid;
            bestDistance = distance;
            bestAgent = agent;
            bestTask = task;
          }
        }
      }
      if (bestAgent == null || bestTask == null) {
        break;
      }
      result.put(bestAgent.getID(), bestTask.target());
      usedAgents.add(bestAgent.getID());
      remainingSlots.computeIfPresent(
          bestTask.target(), (id, slots) -> slots - 1);
    }
    return result;
  }

  /**
   * Pair-specific bid. Eight travel cycles roughly halve a task's value.
   */
  public static double travelAdjustedUtility(
      double utility, int travelCycles) {
    if (!Double.isFinite(utility) || utility <= 0.0) {
      return Double.NEGATIVE_INFINITY;
    }
    return utility / (1.0 + Math.max(0, travelCycles) * 0.12);
  }

  private static boolean pairComesFirst(
      int distance, CxTask task, Human agent,
      int bestDistance, CxTask bestTask, Human bestAgent) {
    if (distance != bestDistance) {
      return distance < bestDistance;
    }
    if (bestTask == null
        || task.target().getValue()
            != bestTask.target().getValue()) {
      return bestTask == null
          || task.target().getValue()
              < bestTask.target().getValue();
    }
    return bestAgent == null
        || agent.getID().getValue()
            < bestAgent.getID().getValue();
  }

  public static int safeDistance(
      WorldInfo worldInfo, EntityID from, EntityID to) {
    if (from == null || to == null) {
      return Integer.MAX_VALUE;
    }
    int distance = worldInfo.getDistance(from, to);
    return distance >= 0 ? distance : Integer.MAX_VALUE;
  }
}
