package meteor.path;

import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.module.algorithm.PathPlanning;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import rescuecore2.standard.entities.Area;
import rescuecore2.worldmodel.Entity;
import rescuecore2.worldmodel.EntityID;

/**
 * Multi-goal A* that fails safely when no destination is reachable.
 */
public final class CxSafePathPlanning extends PathPlanning {

  private final Map<EntityID, Set<EntityID>> graph = new HashMap<>();
  private EntityID from;
  private Collection<EntityID> destinations = Collections.emptySet();
  private List<EntityID> result;

  public CxSafePathPlanning(
      AgentInfo ai, WorldInfo wi, ScenarioInfo si,
      ModuleManager moduleManager, DevelopData developData) {
    super(ai, wi, si, moduleManager, developData);
    for (Entity entity : worldInfo) {
      if (entity instanceof Area area) {
        graph.put(area.getID(), new HashSet<>(area.getNeighbours()));
      }
    }
  }

  @Override
  public List<EntityID> getResult() {
    return result;
  }

  @Override
  public PathPlanning setFrom(EntityID id) {
    from = id;
    return this;
  }

  @Override
  public PathPlanning setDestination(Collection<EntityID> targets) {
    destinations = targets == null
        ? Collections.emptySet() : new HashSet<>(targets);
    return this;
  }

  @Override
  public PathPlanning calc() {
    result = null;
    if (from == null || !graph.containsKey(from) || destinations.isEmpty()) {
      return this;
    }

    Set<EntityID> goals = new HashSet<>();
    for (EntityID destination : destinations) {
      if (destination != null && graph.containsKey(destination)) {
        goals.add(destination);
      }
    }
    if (goals.isEmpty()) {
      return this;
    }
    if (goals.contains(from)) {
      result = List.of(from);
      return this;
    }

    PriorityQueue<Node> open = new PriorityQueue<>(
        Comparator.comparingDouble(Node::estimate)
            .thenComparingInt(node -> node.id().getValue()));
    Map<EntityID, Double> costs = new HashMap<>();
    Map<EntityID, EntityID> parents = new HashMap<>();
    Set<EntityID> closed = new HashSet<>();

    costs.put(from, 0.0);
    open.add(new Node(from, 0.0, heuristic(from, goals)));

    while (!open.isEmpty()) {
      Node current = open.poll();
      if (closed.contains(current.id())) {
        continue;
      }
      double best = costs.getOrDefault(
          current.id(), Double.POSITIVE_INFINITY);
      if (current.cost() > best) {
        continue;
      }
      if (goals.contains(current.id())) {
        result = reconstruct(current.id(), parents);
        return this;
      }
      closed.add(current.id());

      for (EntityID neighbour :
          graph.getOrDefault(current.id(), Collections.emptySet())) {
        if (!graph.containsKey(neighbour) || closed.contains(neighbour)) {
          continue;
        }
        double nextCost =
            current.cost() + edgeCost(current.id(), neighbour);
        if (nextCost >= costs.getOrDefault(
            neighbour, Double.POSITIVE_INFINITY)) {
          continue;
        }
        costs.put(neighbour, nextCost);
        parents.put(neighbour, current.id());
        open.add(new Node(
            neighbour, nextCost, heuristic(neighbour, goals)));
      }
    }
    return this;
  }

  private double edgeCost(EntityID first, EntityID second) {
    int distance = worldInfo.getDistance(first, second);
    return distance > 0 ? distance : 1.0;
  }

  private double heuristic(EntityID id, Set<EntityID> goals) {
    double minimum = Double.POSITIVE_INFINITY;
    for (EntityID goal : goals) {
      int distance = worldInfo.getDistance(id, goal);
      if (distance >= 0) {
        minimum = Math.min(minimum, distance);
      }
    }
    return Double.isFinite(minimum) ? minimum : 0.0;
  }

  private List<EntityID> reconstruct(
      EntityID goal, Map<EntityID, EntityID> parents) {
    List<EntityID> path = new ArrayList<>();
    EntityID current = goal;
    while (current != null) {
      path.add(current);
      if (current.equals(from)) {
        Collections.reverse(path);
        return path;
      }
      current = parents.get(current);
    }
    return null;
  }

  private record Node(EntityID id, double cost, double heuristic) {

    private double estimate() {
      return cost + heuristic;
    }
  }
}
