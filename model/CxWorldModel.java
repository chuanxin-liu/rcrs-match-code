package meteor.model;

import static rescuecore2.standard.entities.StandardEntityURN.AMBULANCE_TEAM;
import static rescuecore2.standard.entities.StandardEntityURN.CIVILIAN;
import static rescuecore2.standard.entities.StandardEntityURN.FIRE_BRIGADE;
import static rescuecore2.standard.entities.StandardEntityURN.REFUGE;

import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.WorldInfo;
import java.util.ArrayList;
import java.util.List;
import meteor.allocation.CxAllocation;
import meteor.task.CxTask;
import meteor.task.CxTaskUtility;
import meteor.rescue.CxRescueLedger;
import rescuecore2.standard.entities.AmbulanceTeam;
import rescuecore2.standard.entities.Area;
import rescuecore2.standard.entities.Building;
import rescuecore2.standard.entities.Civilian;
import rescuecore2.standard.entities.FireBrigade;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * Score-oriented view of the information currently known by one agent.
 */
public final class CxWorldModel {

  private static final int APPROXIMATE_MOVE_DISTANCE = 30000;

  private final AgentInfo agentInfo;
  private final WorldInfo worldInfo;

  public CxWorldModel(AgentInfo agentInfo, WorldInfo worldInfo) {
    this.agentInfo = agentInfo;
    this.worldInfo = worldInfo;
  }

  public List<Human> activeAgents(StandardEntityURN type) {
    List<Human> result = new ArrayList<>();
    for (StandardEntity entity : worldInfo.getEntitiesOfType(type)) {
      if (entity instanceof Human human
          && human.isPositionDefined()
          && (!human.isHPDefined() || human.getHP() > 0)
          && (!human.isBuriednessDefined() || human.getBuriedness() == 0)) {
        result.add(human);
      }
    }
    return result;
  }

  public List<CxTask> civilianTasks(StandardEntityURN responderType) {
    boolean excavation = responderType == FIRE_BRIGADE;
    boolean transport = responderType == AMBULANCE_TEAM;
    List<Human> responders = activeAgents(responderType);
    List<CxTask> tasks = new ArrayList<>();
    for (StandardEntity entity : worldInfo.getEntitiesOfType(CIVILIAN)) {
      if (!(entity instanceof Civilian civilian)
          || !isActionable(civilian)) {
        continue;
      }
      int observedBuriedness = civilian.isBuriednessDefined()
          ? civilian.getBuriedness() : 0;
      int buriedness = excavation
          ? CxRescueLedger.effectiveBuriedness(civilian)
          : observedBuriedness;
      if (excavation && buriedness <= 0) {
        continue;
      }
      // Ambulances are assigned before excavation finishes so they can wait at
      // the pickup building.  This removes the post-extraction dispatch delay.
      if (transport && !needsTransport(civilian)) {
        continue;
      }
      EntityID location = civilian.getPosition();
      int travelCycles = nearestTravelCycles(responders, location);
      int hp = civilian.isHPDefined() ? civilian.getHP() : 10000;
      int damage = civilian.isDamageDefined() ? civilian.getDamage() : 0;
      int life = CxTaskUtility.deathCycles(hp, damage);
      int slots = excavation
          ? CxTaskUtility.requiredRescuers(
              buriedness, life, travelCycles)
          : 1;
      int effectiveWork = excavation
          ? (buriedness + slots - 1) / slots
          : buriedness;
      double utility = CxTaskUtility.civilianPriority(
          hp, damage, effectiveWork, travelCycles, transport);
      tasks.add(new CxTask(
          civilian.getID(), location, utility, slots));
    }
    return tasks;
  }

  public int distanceCycles(EntityID from, EntityID to) {
    int distance = CxAllocation.safeDistance(worldInfo, from, to);
    if (distance == Integer.MAX_VALUE) {
      return 10000;
    }
    return Math.max(0,
        (distance + APPROXIMATE_MOVE_DISTANCE - 1)
            / APPROXIMATE_MOVE_DISTANCE);
  }

  public double civilianThreat(Building building, int radius) {
    double value = 0.0;
    for (StandardEntity entity : worldInfo.getEntitiesOfType(CIVILIAN)) {
      if (!(entity instanceof Civilian civilian)
          || !isActionable(civilian)) {
        continue;
      }
      int damage = civilian.isDamageDefined()
          ? civilian.getDamage() : 0;
      int buriedness = civilian.isBuriednessDefined()
          ? civilian.getBuriedness() : 0;
      if (damage <= 0 && buriedness <= 0) {
        continue;
      }
      if (building.getID().equals(civilian.getPosition())) {
        value += 2_000_000.0;
        continue;
      }
      int distance = CxAllocation.safeDistance(
          worldInfo, building.getID(), civilian.getPosition());
      if (distance < radius) {
        value += 600_000.0
            * (radius - distance) / Math.max(1.0, radius);
      }
    }
    return value;
  }

  public AgentInfo agentInfo() {
    return agentInfo;
  }

  private int nearestTravelCycles(
      List<Human> responders, EntityID destination) {
    int minimum = Integer.MAX_VALUE;
    for (Human responder : responders) {
      minimum = Math.min(minimum, CxAllocation.safeDistance(
          worldInfo, responder.getPosition(), destination));
    }
    return minimum == Integer.MAX_VALUE ? 10000
        : Math.max(0,
            (minimum + APPROXIMATE_MOVE_DISTANCE - 1)
                / APPROXIMATE_MOVE_DISTANCE);
  }

  private boolean isActionable(Civilian civilian) {
    if (!civilian.isPositionDefined()
        || (civilian.isHPDefined() && civilian.getHP() <= 0)) {
      return false;
    }
    StandardEntity position = worldInfo.getEntity(civilian.getPosition());
    return position instanceof Area && position.getStandardURN() != REFUGE;
  }

  private boolean needsTransport(Civilian civilian) {
    // Uninjured civilians autonomously leave burning buildings in this local
    // simulator. Chasing them caused repeated non-adjacent load rejections.
    return civilian.isDamageDefined() && civilian.getDamage() > 0;
  }
}
