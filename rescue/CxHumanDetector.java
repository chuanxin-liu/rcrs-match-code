package meteor.rescue;

import static rescuecore2.standard.entities.StandardEntityURN.AMBULANCE_TEAM;
import static rescuecore2.standard.entities.StandardEntityURN.FIRE_BRIGADE;
import static rescuecore2.standard.entities.StandardEntityURN.REFUGE;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.module.complex.HumanDetector;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.Set;
import meteor.fire.CxFireTaskPlanner;
import meteor.allocation.CxAllocation;
import meteor.model.CxWorldModel;
import meteor.task.CxTask;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.Refuge;
import rescuecore2.standard.entities.Area;
import rescuecore2.standard.entities.Civilian;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * Assigns firefighters to buried civilians and ambulances to transport-ready
 * civilians. This split follows the local simulator rules.
 */
public final class CxHumanDetector extends HumanDetector {

  private final CxWorldModel model;
  private EntityID result;
  private EntityID passengerID;
  private EntityID passengerDestination;

  public CxHumanDetector(
      AgentInfo ai, WorldInfo wi, ScenarioInfo si,
      ModuleManager moduleManager, DevelopData developData) {
    super(ai, wi, si, moduleManager, developData);
    model = new CxWorldModel(ai, wi);
  }

  @Override
  public HumanDetector updateInfo(MessageManager messageManager) {
    super.updateInfo(messageManager);
    return this;
  }

  @Override
  public HumanDetector calc() {
    Human passenger = agentInfo.someoneOnBoard();
    if (passenger != null) {
      CxTransportTaskPlanner.markHandled(
          passenger.getID(), agentInfo.getTime());
      if (!passenger.getID().equals(passengerID)
          || passengerDestination == null) {
        passengerID = passenger.getID();
        List<EntityID> refuges = worldInfo.getEntitiesOfType(REFUGE)
            .stream()
            .filter(Refuge.class::isInstance)
            .map(Refuge.class::cast)
            .sorted(Comparator
                .comparingInt((Refuge refuge) ->
                    refugePenalty(refuge))
                .thenComparingInt(refuge ->
                    CxAllocation.safeDistance(
                        worldInfo, agentInfo.getPosition(),
                        refuge.getID()))
                .thenComparingInt(refuge ->
                    refuge.getID().getValue()))
            .map(StandardEntity::getID)
            .toList();
        passengerDestination = refuges.isEmpty()
            ? null : refuges.get(0);
      }
      // Choose the best usable refuge from distance and current queue pressure.
      result = passengerDestination != null
          ? passengerDestination : passenger.getID();
      return this;
    }
    passengerID = null;
    passengerDestination = null;

    StandardEntityURN role = agentInfo.me().getStandardURN();
    if (role != AMBULANCE_TEAM && role != FIRE_BRIGADE) {
      result = null;
      return this;
    }
    List<CxTask> tasks = model.civilianTasks(role);
    Set<EntityID> readyTransportTargets = role == AMBULANCE_TEAM
        ? CxTransportTaskPlanner.teamReadyTargets(
            readyTransportTargets(tasks), agentInfo.getTime())
        : Set.of();
    if (keepCurrentTarget(
        role, readyTransportTargets)) {
      return this;
    }
    if (role == AMBULANCE_TEAM) {
      tasks = CxTransportTaskPlanner.prioritizeReadyTasks(
          tasks, readyTransportTargets, agentInfo.getTime());
    }
    List<Human> agents = model.activeAgents(role);
    if (role == FIRE_BRIGADE) {
      List<CxTask> unified = new java.util.ArrayList<>(tasks);
      int fireLimit = tasks.isEmpty()
          ? agents.size() : Math.max(2, agents.size() / 10);
      unified.addAll(CxFireTaskPlanner.build(
          worldInfo, model, tasks, fireLimit));
      tasks = unified;
    }
    Map<EntityID, EntityID> assignments =
        CxAllocation.assign(worldInfo, agents, tasks);
    result = assignments.get(agentInfo.getID());
    if (role == FIRE_BRIGADE
        && !(worldInfo.getEntity(result) instanceof Human)) {
      result = null;
    }
    return this;
  }

  @Override
  public EntityID getTarget() {
    return result;
  }

  private int refugePenalty(Refuge refuge) {
    int capacity = refuge.isBedCapacityDefined()
        ? refuge.getBedCapacity() : 1000;
    int occupied = refuge.isOccupiedBedsDefined()
        ? refuge.getOccupiedBeds() : 0;
    int waiting = refuge.isWaitingListSizeDefined()
        ? refuge.getWaitingListSize() : 0;
    return occupied + waiting >= capacity
        ? 1_000_000_000 : waiting * 10_000_000;
  }

  private boolean keepCurrentTarget(
      StandardEntityURN role,
      Set<EntityID> readyTransportTargets) {
    if (!(worldInfo.getEntity(result)
        instanceof Civilian civilian)
        || !civilian.isPositionDefined()
        || (civilian.isHPDefined() && civilian.getHP() <= 0)
        || !(worldInfo.getEntity(civilian.getPosition())
            instanceof Area area)
        || area.getStandardURN() == REFUGE) {
      return false;
    }
    if (role == FIRE_BRIGADE) {
      return CxRescueLedger.effectiveBuriedness(civilian) > 0;
    }
    boolean targetReady = civilian.isBuriednessDefined()
        && civilian.getBuriedness() <= 0;
    return role == AMBULANCE_TEAM
        && civilian.isDamageDefined()
        && civilian.getDamage() > 0
        && (targetReady
            ? readyTransportTargets.contains(civilian.getID())
            : readyTransportTargets.isEmpty());
  }

  private Set<EntityID> readyTransportTargets(
      List<CxTask> tasks) {
    Set<EntityID> ready = new HashSet<>();
    for (CxTask task : tasks) {
      if (worldInfo.getEntity(task.target())
          instanceof Civilian civilian
          // Do not refresh the team-ready board from an indefinitely stale
          // local snapshot. Direct perception or a fresh radio update puts
          // the entity in Changed; the shared board then remembers it long
          // enough for an ambulance to respond.
          && worldInfo.getChanged().getChangedEntities()
              .contains(civilian.getID())
          && civilian.isBuriednessDefined()
          && civilian.getBuriedness() <= 0) {
        ready.add(task.target());
      }
    }
    return ready;
  }
}
