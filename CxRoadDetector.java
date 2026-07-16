package meteor;

import static rescuecore2.standard.entities.StandardEntityURN.AMBULANCE_TEAM;
import static rescuecore2.standard.entities.StandardEntityURN.CIVILIAN;
import static rescuecore2.standard.entities.StandardEntityURN.FIRE_BRIGADE;
import static rescuecore2.standard.entities.StandardEntityURN.GAS_STATION;
import static rescuecore2.standard.entities.StandardEntityURN.POLICE_FORCE;
import static rescuecore2.standard.entities.StandardEntityURN.REFUGE;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.module.algorithm.Clustering;
import adf.core.component.module.algorithm.PathPlanning;
import adf.core.component.module.complex.RoadDetector;
import adf.core.debug.DefaultLogger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.log4j.Logger;
import rescuecore2.standard.entities.Area;
import rescuecore2.standard.entities.Blockade;
import rescuecore2.standard.entities.Building;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.PoliceForce;
import rescuecore2.standard.entities.Road;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

public class CxRoadDetector extends RoadDetector {

  private final Set<Area> openedAreas = new HashSet<>();
  private final Clustering clustering;
  private final PathPlanning pathPlanning;
  private final int crowdMinimumScore;
  private final int crowdResponders;
  private final int targetTimeout;
  private final int targetCooldown;
  private final Map<EntityID, Integer> crowdRoadScores = new HashMap<>();
  private final Map<EntityID, Integer> cooldownUntil = new HashMap<>();

  private EntityID result;
  private String targetReason;
  private final Logger logger;
  private EntityID trackedTarget;
  private EntityID trackedPosition;
  private EntityID trackedPositionTwoTurnsAgo;
  private int noProgressSteps;

  public CxRoadDetector(AgentInfo ai, WorldInfo wi, ScenarioInfo si,
      ModuleManager moduleManager, DevelopData developData) {
    super(ai, wi, si, moduleManager, developData);
    this.logger = DefaultLogger.getLogger(agentInfo.me());
    this.pathPlanning = moduleManager.getModule("SampleRoadDetector.PathPlanning",
        "adf.impl.module.algorithm.DijkstraPathPlanning");
    this.clustering = moduleManager.getModule("SampleRoadDetector.Clustering",
        "adf.impl.module.algorithm.KMeansClustering");
    registerModule(this.clustering);
    registerModule(this.pathPlanning);
    this.crowdMinimumScore = developData.getInteger(
        "CxRoadDetector.crowdMinimumScore", 5);
    this.crowdResponders = developData.getInteger(
        "CxRoadDetector.crowdResponders", 2);
    this.targetTimeout = developData.getInteger(
        "CxRoadDetector.targetTimeout", 12);
    this.targetCooldown = developData.getInteger(
        "CxRoadDetector.targetCooldown", 15);
    this.result = null;
    this.targetReason = "NONE";
    this.trackedTarget = null;
    this.trackedPosition = null;
    this.trackedPositionTwoTurnsAgo = null;
    this.noProgressSteps = 0;
  }

  @Override
  public RoadDetector updateInfo(MessageManager messageManager) {
    logger.debug("Time:" + agentInfo.getTime());
    super.updateInfo(messageManager);

    for (EntityID id : this.worldInfo.getChanged().getChangedEntities()) {
      StandardEntity entity = this.worldInfo.getEntity(id);
      if (entity instanceof Road && !isBlockedRoad(entity)) {
        this.openedAreas.add((Area) entity);
      }
      recordChangedEntity(entity);
    }

    return this;
  }

  @Override
  public RoadDetector calc() {
    EntityID positionID = this.agentInfo.getPosition();
    StandardEntity currentPosition = worldInfo.getEntity(positionID);

    if (!(currentPosition instanceof Area)) {
      clearTarget("INVALID_POSITION");
      recordState(positionID);
      return this;
    }

    Area currentArea = (Area) currentPosition;
    updateTargetProgress(positionID);
    if (!isBlockedRoad(currentArea)) {
      openedAreas.add(currentArea);
    }

    if (isBlockedRoad(currentArea)) {
      setTarget(positionID, "CURRENT_ROAD");
      logger.debug("Clearing current road: " + positionID);
      recordState(positionID);
      return this;
    }

    EntityID nearbyBlockedRoad = getNearbyBlockedRoad(currentArea);
    if (nearbyBlockedRoad != null) {
      setTarget(nearbyBlockedRoad, "NEARBY_ROAD");
      logger.debug("Clearing nearby road: " + nearbyBlockedRoad);
      recordState(positionID);
      return this;
    }

    if (this.result != null && !isBlockedRoad(worldInfo.getEntity(this.result))) {
      logger.debug("Target is already clear: " + this.result);
      clearTarget("TARGET_CLEARED");
    }

    if (positionID.equals(result)) {
      logger.debug("Reach to " + currentPosition + ", resetting target");
      clearTarget("TARGET_REACHED");
    }

    if (this.result == null) {
      List<LinkedHashSet<Area>> targetGroups = calcTargetGroups();
      String[] reasons = {
          "PREFERRED_PRIORITY_IN_CLUSTER", "FALLBACK_PRIORITY_IN_CLUSTER",
          "PREFERRED_PRIORITY_GLOBAL", "FALLBACK_PRIORITY_GLOBAL",
          "CROWD_ACCESS",
          "PREFERRED_BLOCKED_IN_CLUSTER", "FALLBACK_BLOCKED_IN_CLUSTER",
          "PREFERRED_BLOCKED_GLOBAL", "FALLBACK_BLOCKED_GLOBAL"
      };
      for (int i = 0; i < targetGroups.size(); i++) {
        LinkedHashSet<Area> targets = targetGroups.get(i);
        if (targets.isEmpty()) {
          continue;
        }

        EntityID selected = selectNearestTarget(positionID, targets);
        if (selected != null) {
          setTarget(selected, reasons[i]);
          logger.debug("Selected Target: " + this.result + " from " + targets);
          break;
        }
      }
    }

    recordState(positionID);
    return this;
  }

  /**
   * Record only entities newly perceived or changed this timestep. The CX_ENTITY
   * prefix makes these lines easy to filter without mixing them with framework logs.
   */
  private void recordChangedEntity(StandardEntity entity) {
    if (entity instanceof Road) {
      Road road = (Road) entity;
      int blockadeCount = road.isBlockadesDefined() ? road.getBlockades().size() : -1;
      logger.info("CX_ENTITY time=" + agentInfo.getTime()
          + " observer=" + agentInfo.getID().getValue()
          + " type=ROAD id=" + road.getID().getValue()
          + " status=" + (isBlockedRoad(road) ? "BLOCKED" : "OPEN")
          + " blockades=" + blockadeCount
          + " repairCost=" + getRepairCost(road));
      return;
    }

    if (entity instanceof Human) {
      Human human = (Human) entity;
      logger.info("CX_ENTITY time=" + agentInfo.getTime()
          + " observer=" + agentInfo.getID().getValue()
          + " type=" + human.getStandardURN()
          + " id=" + human.getID().getValue()
          + " position=" + (human.isPositionDefined()
              ? human.getPosition().getValue() : -1)
          + " hp=" + (human.isHPDefined() ? human.getHP() : -1)
          + " damage=" + (human.isDamageDefined() ? human.getDamage() : -1)
          + " buriedness=" + (human.isBuriednessDefined()
              ? human.getBuriedness() : -1));
      return;
    }

    if (entity instanceof Building) {
      Building building = (Building) entity;
      logger.info("CX_ENTITY time=" + agentInfo.getTime()
          + " observer=" + agentInfo.getID().getValue()
          + " type=" + building.getStandardURN()
          + " id=" + building.getID().getValue()
          + " fieryness=" + (building.isFierynessDefined()
              ? building.getFieryness() : -1)
          + " temperature=" + (building.isTemperatureDefined()
              ? building.getTemperature() : -1));
    }
  }

  private int getRepairCost(Road road) {
    if (!road.isBlockadesDefined()) {
      return -1;
    }

    int total = 0;
    boolean hasKnownCost = false;
    for (EntityID blockadeID : road.getBlockades()) {
      StandardEntity entity = worldInfo.getEntity(blockadeID);
      if (entity instanceof Blockade && ((Blockade) entity).isRepairCostDefined()) {
        total += ((Blockade) entity).getRepairCost();
        hasKnownCost = true;
      }
    }
    return hasKnownCost ? total : -1;
  }

  private void setTarget(EntityID target, String reason) {
    if (target == null) {
      clearTarget("NULL_TARGET");
      return;
    }

    if (!target.equals(this.result) || !reason.equals(this.targetReason)) {
      String crowdData = reason.equals("CROWD_ACCESS")
          ? " crowdScore=" + this.crowdRoadScores.getOrDefault(target, 0)
          : "";
      logger.info("CX_EVENT time=" + agentInfo.getTime()
          + " agent=" + agentInfo.getID().getValue()
          + " event=TARGET_SELECTED target=" + target.getValue()
          + " reason=" + reason + crowdData);
    }
    this.result = target;
    this.targetReason = reason;
  }

  private void clearTarget(String reason) {
    if (this.result != null) {
      logger.info("CX_EVENT time=" + agentInfo.getTime()
          + " agent=" + agentInfo.getID().getValue()
          + " event=" + reason + " target=" + this.result.getValue()
          + " previousReason=" + this.targetReason);
    }
    this.result = null;
    this.targetReason = "NONE";
  }

  private void recordState(EntityID positionID) {
    int blockedRoads = 0;
    for (StandardEntity entity
        : worldInfo.getEntitiesOfType(StandardEntityURN.ROAD)) {
      if (isBlockedRoad(entity)) {
        blockedRoads++;
      }
    }

    logger.info("CX_STATE time=" + agentInfo.getTime()
        + " agent=" + agentInfo.getID().getValue()
        + " position=" + (positionID == null ? -1 : positionID.getValue())
        + " target=" + (result == null ? -1 : result.getValue())
        + " reason=" + targetReason
        + " knownBlockedRoads=" + blockedRoads
        + " knownOpenAreas=" + openedAreas.size());
  }

  private EntityID getNearbyBlockedRoad(Area area) {
    for (EntityID id : area.getNeighbours()) {
      StandardEntity entity = worldInfo.getEntity(id);
      if (isBlockedRoad(entity) && !isOnCooldown(id)) {
        return id;
      }
    }
    return null;
  }

  private EntityID selectNearestTarget(EntityID from, Collection<Area> targets) {
    this.pathPlanning.setFrom(from);
    this.pathPlanning.setDestination(toEntityIds(targets));
    List<EntityID> path = this.pathPlanning.calc().getResult();
    if (path != null && !path.isEmpty()) {
      return path.get(path.size() - 1);
    }
    return null;
  }

  /**
   * Give up a remote target temporarily when this police has made no area-level
   * progress for too long. A police standing on the target road is deliberately
   * exempt: in that case it should keep clearing its own road rather than leave.
   */
  private void updateTargetProgress(EntityID positionID) {
    boolean sameTarget = this.result != null
        && this.result.equals(this.trackedTarget);
    boolean stalled = positionID != null
        && (positionID.equals(this.trackedPosition)
            || positionID.equals(this.trackedPositionTwoTurnsAgo));
    if (sameTarget && stalled) {
      this.noProgressSteps++;
    } else {
      this.noProgressSteps = 0;
    }

    EntityID timedOutTarget = null;
    if (this.result != null
        && !this.result.equals(positionID)
        && this.noProgressSteps >= this.targetTimeout) {
      timedOutTarget = this.result;
    }

    this.trackedPositionTwoTurnsAgo = this.trackedPosition;
    this.trackedPosition = positionID;
    this.trackedTarget = this.result;

    if (timedOutTarget != null) {
      int until = this.agentInfo.getTime() + this.targetCooldown;
      this.cooldownUntil.put(timedOutTarget, until);
      this.logger.info("CX_COOLDOWN time=" + this.agentInfo.getTime()
          + " agent=" + this.agentInfo.getID().getValue()
          + " target=" + timedOutTarget.getValue()
          + " noProgressSteps=" + this.noProgressSteps
          + " until=" + until);
      clearTarget("TARGET_TIMEOUT");
      this.noProgressSteps = 0;
      this.trackedTarget = null;
    }
  }

  private boolean isOnCooldown(EntityID id) {
    if (id == null) {
      return false;
    }
    Integer until = this.cooldownUntil.get(id);
    if (until == null) {
      return false;
    }
    if (this.agentInfo.getTime() >= until) {
      this.cooldownUntil.remove(id);
      return false;
    }
    return true;
  }

  private Collection<EntityID> toEntityIds(Collection<? extends StandardEntity> entities) {
    ArrayList<EntityID> eids = new ArrayList<>();
    for (StandardEntity standardEntity : entities) {
      eids.add(standardEntity.getID());
    }
    return eids;
  }

  private List<LinkedHashSet<Area>> calcTargetGroups() {
    LinkedHashSet<Area> priorityTargets = new LinkedHashSet<>();
    LinkedHashSet<Area> allBlockedRoads = new LinkedHashSet<>();
    LinkedHashSet<Area> crowdTargets = calcCrowdTargets();

    for (StandardEntity e : this.worldInfo.getEntitiesOfType(REFUGE, GAS_STATION)) {
      addBlockedAccessRoads(priorityTargets, e);
    }

    for (StandardEntity e : this.worldInfo.getEntitiesOfType(
        CIVILIAN, AMBULANCE_TEAM, FIRE_BRIGADE, POLICE_FORCE)) {
      if (isValidHuman(e)) {
        Human h = (Human) e;
        addBlockedAccessRoads(priorityTargets, worldInfo.getEntity(h.getPosition()));
      }
    }

    for (StandardEntity e : this.worldInfo.getEntitiesOfType(StandardEntityURN.ROAD)) {
      addBlockedRoad(allBlockedRoads, e);
    }

    LinkedHashSet<Area> priorityInCluster = filterInCluster(priorityTargets);
    LinkedHashSet<Area> blockedInCluster = filterInCluster(allBlockedRoads);
    LinkedHashSet<Area> preferredPriorityInCluster = filterPreferredForMe(
        priorityInCluster, 1);
    LinkedHashSet<Area> preferredPriorityGlobal = filterPreferredForMe(
        priorityTargets, 1);
    LinkedHashSet<Area> preferredCrowdTargets = filterPreferredForMe(
        crowdTargets, this.crowdResponders);
    LinkedHashSet<Area> preferredBlockedInCluster = filterPreferredForMe(
        blockedInCluster, 1);
    LinkedHashSet<Area> preferredBlockedGlobal = filterPreferredForMe(
        allBlockedRoads, 1);

    List<LinkedHashSet<Area>> groups = new ArrayList<>();
    groups.add(preferredPriorityInCluster);
    groups.add(priorityInCluster);
    groups.add(preferredPriorityGlobal);
    groups.add(priorityTargets);
    groups.add(preferredCrowdTargets);
    groups.add(preferredBlockedInCluster);
    groups.add(blockedInCluster);
    groups.add(preferredBlockedGlobal);
    groups.add(allBlockedRoads);
    return groups;
  }

  /**
   * Convert known concentrations of living people into blocked-road tasks.
   * Healthy civilians count as one; emergency workers and people needing
   * rescue receive extra weight. Only the high-value half of the currently
   * known crowd tasks is kept, so a large gathering is handled before a few
   * scattered civilians.
   */
  private LinkedHashSet<Area> calcCrowdTargets() {
    this.crowdRoadScores.clear();
    Map<EntityID, Integer> areaScores = new HashMap<>();

    for (StandardEntity entity : this.worldInfo.getEntitiesOfType(
        CIVILIAN, AMBULANCE_TEAM, FIRE_BRIGADE)) {
      Human human = (Human) entity;
      if (!human.isPositionDefined()
          || (human.isHPDefined() && human.getHP() <= 0)) {
        continue;
      }

      int score = entity.getStandardURN() == CIVILIAN ? 1 : 5;
      if (human.isDamageDefined() && human.getDamage() > 0) {
        score += 10;
      }
      if (human.isBuriednessDefined() && human.getBuriedness() > 0) {
        score += 20;
      }
      areaScores.merge(human.getPosition(), score, Integer::sum);
    }

    Collection<EntityID> refuges = new ArrayList<>();
    for (StandardEntity refuge : this.worldInfo.getEntitiesOfType(REFUGE)) {
      refuges.add(refuge.getID());
    }

    for (Map.Entry<EntityID, Integer> entry : areaScores.entrySet()) {
      int score = entry.getValue();
      if (score < this.crowdMinimumScore) {
        continue;
      }

      StandardEntity position = this.worldInfo.getEntity(entry.getKey());
      if (!(position instanceof Area)) {
        continue;
      }

      Set<EntityID> roadsForCrowd = new HashSet<>();
      addCrowdRoad(roadsForCrowd, position);
      for (EntityID neighbour : ((Area) position).getNeighbours()) {
        addCrowdRoad(roadsForCrowd, this.worldInfo.getEntity(neighbour));
      }

      if (!refuges.isEmpty()) {
        this.pathPlanning.setFrom(entry.getKey());
        this.pathPlanning.setDestination(refuges);
        List<EntityID> path = this.pathPlanning.calc().getResult();
        if (path != null) {
          for (EntityID areaID : path) {
            StandardEntity pathEntity = this.worldInfo.getEntity(areaID);
            if (isBlockedRoad(pathEntity) && !isOnCooldown(areaID)) {
              roadsForCrowd.add(areaID);
              break;
            }
          }
        }
      }

      for (EntityID roadID : roadsForCrowd) {
        this.crowdRoadScores.merge(roadID, score, Integer::sum);
      }
    }

    List<Map.Entry<EntityID, Integer>> ranked = new ArrayList<>(
        this.crowdRoadScores.entrySet());
    ranked.sort(Map.Entry.<EntityID, Integer>comparingByValue().reversed()
        .thenComparingInt(value -> value.getKey().getValue()));
    int maximumScore = ranked.isEmpty() ? 0 : ranked.get(0).getValue();
    int cutoff = Math.max(this.crowdMinimumScore, maximumScore / 2);

    LinkedHashSet<Area> targets = new LinkedHashSet<>();
    for (Map.Entry<EntityID, Integer> entry : ranked) {
      if (entry.getValue() < cutoff) {
        break;
      }
      StandardEntity entity = this.worldInfo.getEntity(entry.getKey());
      if (entity instanceof Area && !isOnCooldown(entry.getKey())) {
        targets.add((Area) entity);
      }
    }
    return targets;
  }

  private void addCrowdRoad(Set<EntityID> targets, StandardEntity entity) {
    if (isBlockedRoad(entity) && !isOnCooldown(entity.getID())) {
      targets.add(entity.getID());
    }
  }

  /**
   * Prefer the currently closest healthy police without discarding the target.
   * The unfiltered groups are added immediately after the preferred groups, so
   * incomplete perception can no longer leave a known blocked road unhandled.
   */
  private LinkedHashSet<Area> filterPreferredForMe(
      Collection<Area> targetAreas, int responderCount) {
    LinkedHashSet<Area> preferred = new LinkedHashSet<>();
    for (Area target : targetAreas) {
      List<PoliceDistance> candidates = new ArrayList<>();
      for (StandardEntity entity
          : worldInfo.getEntitiesOfType(POLICE_FORCE)) {
        PoliceForce police = (PoliceForce) entity;
        if (!police.isPositionDefined()
            || (police.isHPDefined() && police.getHP() <= 0)
            || (police.isBuriednessDefined() && police.getBuriedness() > 0)) {
          continue;
        }

        int distance = worldInfo.getDistance(police, target);
        if (distance < 0) {
          continue;
        }
        candidates.add(new PoliceDistance(police.getID(), distance));
      }

      candidates.sort(Comparator
          .comparingInt((PoliceDistance value) -> value.distance)
          .thenComparingInt(value -> value.id.getValue()));
      int limit = Math.min(Math.max(responderCount, 1), candidates.size());
      boolean isPreferred = candidates.isEmpty();
      for (int i = 0; i < limit; i++) {
        if (candidates.get(i).id.equals(agentInfo.getID())) {
          isPreferred = true;
          break;
        }
      }
      if (isPreferred) {
        preferred.add(target);
      }
    }
    return preferred;
  }

  private void addBlockedAccessRoads(Set<Area> targets, StandardEntity entity) {
    if (entity == null) {
      return;
    }

    if (isBlockedRoad(entity)) {
      addBlockedRoad(targets, entity);
      return;
    }

    if (entity instanceof Area) {
      Area area = (Area) entity;
      for (EntityID id : area.getNeighbours()) {
        addBlockedRoad(targets, worldInfo.getEntity(id));
      }
    }
  }

  private void addBlockedRoad(Set<Area> targets, StandardEntity entity) {
    if (isBlockedRoad(entity) && !isOnCooldown(entity.getID())) {
      targets.add((Area) entity);
    }
  }

  private boolean isBlockedRoad(StandardEntity entity) {
    if (!(entity instanceof Road)) {
      return false;
    }
    Road road = (Road) entity;
    if (!road.isBlockadesDefined() || road.getBlockades().isEmpty()) {
      return false;
    }

    for (EntityID blockadeID : road.getBlockades()) {
      StandardEntity blockade = worldInfo.getEntity(blockadeID);
      if (blockade == null) {
        return true;
      }
      if (blockade instanceof rescuecore2.standard.entities.Blockade
          && ((rescuecore2.standard.entities.Blockade) blockade).isRepairCostDefined()
          && ((rescuecore2.standard.entities.Blockade) blockade).getRepairCost() > 0) {
        return true;
      }
    }
    return false;
  }

  private LinkedHashSet<Area> filterInCluster(Collection<Area> targetAreas) {
    int clusterIndex = clustering.getClusterIndex(this.agentInfo.getID());
    HashSet<StandardEntity> inCluster = new HashSet<>(
        clustering.getClusterEntities(clusterIndex));
    LinkedHashSet<Area> clusterTargets = new LinkedHashSet<>();
    for (Area target : targetAreas) {
      if (inCluster.contains(target)) {
        clusterTargets.add(target);
      }
    }
    return clusterTargets;
  }

  @Override
  public EntityID getTarget() {
    return this.result;
  }

  private static class PoliceDistance {
    private final EntityID id;
    private final int distance;

    PoliceDistance(EntityID id, int distance) {
      this.id = id;
      this.distance = distance;
    }
  }

  private boolean isValidHuman(StandardEntity entity) {
    if (!(entity instanceof Human)) {
      return false;
    }

    Human target = (Human) entity;
    if (!target.isHPDefined() || target.getHP() == 0) {
      return false;
    }
    if (!target.isPositionDefined()) {
      return false;
    }
    if (target.isBuriednessDefined() && target.getBuriedness() > 0) {
      return true;
    }
    if (!target.isDamageDefined() || target.getDamage() == 0) {
      return false;
    }

    StandardEntity position = worldInfo.getPosition(target);
    if (position == null) {
      return false;
    }

    StandardEntityURN positionURN = position.getStandardURN();
    return positionURN != REFUGE && positionURN != AMBULANCE_TEAM;
  }
}
