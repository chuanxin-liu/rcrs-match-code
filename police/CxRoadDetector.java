package meteor.police;

import static rescuecore2.standard.entities.StandardEntityURN.AMBULANCE_TEAM;
import static rescuecore2.standard.entities.StandardEntityURN.FIRE_BRIGADE;
import static rescuecore2.standard.entities.StandardEntityURN.HYDRANT;
import static rescuecore2.standard.entities.StandardEntityURN.POLICE_FORCE;
import static rescuecore2.standard.entities.StandardEntityURN.REFUGE;
import static rescuecore2.standard.entities.StandardEntityURN.ROAD;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.module.algorithm.PathPlanning;
import adf.core.component.module.complex.RoadDetector;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import meteor.allocation.CxAllocation;
import meteor.model.CxWorldModel;
import meteor.task.CxTask;
import rescuecore2.standard.entities.Area;
import rescuecore2.standard.entities.Blockade;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.Road;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * Clears roads by their contribution to the civilian rescue chain.
 */
public final class CxRoadDetector extends RoadDetector {

  private static final int CRITICAL_RADIUS = 45000;
  private static final double RESPONDER_BLOCKED_BONUS = 2_000_000.0;

  private final CxWorldModel model;
  private final PathPlanning pathPlanning;
  private EntityID result;
  private int resultSince = -1;

  public CxRoadDetector(
      AgentInfo ai, WorldInfo wi, ScenarioInfo si,
      ModuleManager moduleManager, DevelopData developData) {
    super(ai, wi, si, moduleManager, developData);
    model = new CxWorldModel(ai, wi);
    pathPlanning = moduleManager.getModule(
        "CxRoadDetector.PathPlanning",
        "meteor.path.CxSafePathPlanning");
    registerModule(pathPlanning);
  }

  @Override
  public RoadDetector updateInfo(MessageManager messageManager) {
    super.updateInfo(messageManager);
    if (result != null && !isBlockedRoad(result)) {
      result = null;
      resultSince = -1;
    }
    return this;
  }

  @Override
  public RoadDetector calc() {
    // A police officer already standing in a blocked road must first open its
    // own escape corridor. Without this guard, global allocation can send it
    // elsewhere even though ordinary movement cannot leave the blockade.
    EntityID currentPosition = agentInfo.getPosition();
    if (isBlockedRoad(currentPosition)) {
      if (!currentPosition.equals(result)) {
        resultSince = agentInfo.getTime();
      }
      result = currentPosition;
      return this;
    }

    // A short commitment prevents one new observation from changing the clear
    // target every cycle, but completed roads are released immediately above.
    if (result != null && isBlockedRoad(result)
        && agentInfo.getTime() - resultSince < 3) {
      return this;
    }

    List<Road> blocked = new ArrayList<>();
    for (StandardEntity entity : worldInfo.getEntitiesOfType(ROAD, HYDRANT)) {
      if (entity instanceof Road road && isBlockedRoad(road.getID())) {
        blocked.add(road);
      }
    }
    if (blocked.isEmpty()) {
      result = null;
      return this;
    }

    List<CxTask> rescueTasks = new ArrayList<>();
    rescueTasks.addAll(model.civilianTasks(FIRE_BRIGADE));
    rescueTasks.addAll(model.civilianTasks(AMBULANCE_TEAM));
    Map<EntityID, Double> strategic = strategicRoadValues(
        blocked, rescueTasks);

    List<CxTask> roadTasks = new ArrayList<>();
    for (Road road : blocked) {
      int blockedResponders = countBlockedResponders(road.getID());
      double utility = roadUtility(
          strategic.getOrDefault(road.getID(), 0.0),
          road.getNeighbours().size(),
          clearingCycles(road),
          blockedResponders);
      roadTasks.add(new CxTask(
          road.getID(), road.getID(), utility, 1));
    }

    List<Human> police = model.activeAgents(POLICE_FORCE);
    EntityID next = CxAllocation.assign(
        worldInfo, police, roadTasks).get(agentInfo.getID());
    if (next != null && !next.equals(result)) {
      resultSince = agentInfo.getTime();
    }
    result = next;
    return this;
  }

  @Override
  public EntityID getTarget() {
    return result;
  }

  private Map<EntityID, Double> strategicRoadValues(
      List<Road> roads, List<CxTask> rescueTasks) {
    Map<EntityID, Double> values = new HashMap<>();
    for (Road road : roads) {
      values.put(road.getID(), 0.0);
    }

    List<CxTask> important = rescueTasks.stream()
        .sorted(Comparator.comparingDouble(CxTask::utility).reversed())
        .limit(24)
        .toList();
    List<Human> responders = new ArrayList<>();
    responders.addAll(model.activeAgents(FIRE_BRIGADE));
    responders.addAll(model.activeAgents(AMBULANCE_TEAM));
    for (CxTask task : important) {
      Human origin = responders.stream()
          .filter(human -> human.isPositionDefined())
          .min(Comparator
              .comparingInt((Human human) -> CxAllocation.safeDistance(
                  worldInfo, human.getPosition(), task.location()))
              .thenComparingInt(human -> human.getID().getValue()))
          .orElse(null);
      if (origin != null) {
        addFirstBlockedRoad(
            origin.getPosition(), task.location(),
            task.utility(), values);
      }
      // Transport from the civilian building to a refuge is part of the same
      // scoring chain and is often a different corridor.
      addFirstBlockedRoadToAny(
          task.location(), worldInfo.getEntityIDsOfType(REFUGE),
          task.utility() * 0.75, values);
    }

    for (Road road : roads) {
      double value = values.getOrDefault(road.getID(), 0.0);
      for (CxTask task : rescueTasks) {
        StandardEntity location = worldInfo.getEntity(task.location());
        if (location instanceof Area area
            && area.getNeighbours().contains(road.getID())) {
          value += task.utility();
          continue;
        }
        int distance = CxAllocation.safeDistance(
            worldInfo, road.getID(), task.location());
        if (distance < CRITICAL_RADIUS) {
          value += task.utility()
              * (CRITICAL_RADIUS - distance)
              / (CRITICAL_RADIUS * 3.0);
        }
      }
      for (StandardEntity refuge : worldInfo.getEntitiesOfType(REFUGE)) {
        if (refuge instanceof Area area
            && area.getNeighbours().contains(road.getID())) {
          value += 900_000.0;
        }
      }
      values.put(road.getID(), value);
    }
    return values;
  }

  private void addFirstBlockedRoad(
      EntityID from, EntityID to, double utility,
      Map<EntityID, Double> values) {
    if (from == null || to == null) {
      return;
    }
    pathPlanning.setFrom(from);
    pathPlanning.setDestination(to);
    addFirstBlocked(pathPlanning.calc().getResult(), utility, values);
  }

  private void addFirstBlockedRoadToAny(
      EntityID from, java.util.Collection<EntityID> destinations,
      double utility, Map<EntityID, Double> values) {
    if (from == null || destinations.isEmpty()) {
      return;
    }
    pathPlanning.setFrom(from);
    pathPlanning.setDestination(destinations);
    addFirstBlocked(pathPlanning.calc().getResult(), utility, values);
  }

  private void addFirstBlocked(
      List<EntityID> path, double utility,
      Map<EntityID, Double> values) {
    if (path == null) {
      return;
    }
    for (EntityID id : path) {
      if (isBlockedRoad(id)) {
        values.merge(id, utility, Double::sum);
        return;
      }
    }
  }

  private int clearingCycles(Road road) {
    if (!road.isBlockadesDefined()) {
      return 0;
    }
    long repair = 0;
    for (EntityID blockadeID : road.getBlockades()) {
      StandardEntity entity = worldInfo.getEntity(blockadeID);
      if (entity instanceof Blockade blockade
          && blockade.isRepairCostDefined()) {
        repair += blockade.getRepairCost();
      }
    }
    int rate = Math.max(1, scenarioInfo.getClearRepairRate());
    return (int) Math.min(1000, (repair + rate - 1) / rate);
  }

  /**
   * Keeps every observed blockade assignable while still preferring cheap,
   * strategic roads. V4 subtracted repair cost and accidentally made heavily
   * blocked roads negative; the allocator correctly discarded those tasks.
   */
  static double roadUtility(
      double strategicValue, int neighbourCount,
      int clearingCycles, int blockedResponders) {
    double importance = Math.max(0.0, strategicValue)
        + Math.max(0, neighbourCount) * 12_000.0
        + 25_000.0
        + Math.max(0, blockedResponders) * RESPONDER_BLOCKED_BONUS;
    double effort = 1.0
        + Math.min(1000, Math.max(0, clearingCycles)) * 0.08;
    return importance / effort;
  }

  private int countBlockedResponders(EntityID roadID) {
    int count = 0;
    for (StandardEntityURN role :
        List.of(FIRE_BRIGADE, AMBULANCE_TEAM)) {
      for (Human responder : model.activeAgents(role)) {
        if (roadID.equals(responder.getPosition())) {
          count++;
        }
      }
    }
    return count;
  }

  private boolean isBlockedRoad(EntityID id) {
    StandardEntity entity = worldInfo.getEntity(id);
    return entity instanceof Road road
        && road.isBlockadesDefined()
        && !road.getBlockades().isEmpty();
  }
}
