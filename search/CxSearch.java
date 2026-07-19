package meteor.search;

import static rescuecore2.standard.entities.StandardEntityURN.AMBULANCE_CENTRE;
import static rescuecore2.standard.entities.StandardEntityURN.AMBULANCE_TEAM;
import static rescuecore2.standard.entities.StandardEntityURN.BUILDING;
import static rescuecore2.standard.entities.StandardEntityURN.FIRE_BRIGADE;
import static rescuecore2.standard.entities.StandardEntityURN.FIRE_STATION;
import static rescuecore2.standard.entities.StandardEntityURN.GAS_STATION;
import static rescuecore2.standard.entities.StandardEntityURN.POLICE_FORCE;
import static rescuecore2.standard.entities.StandardEntityURN.POLICE_OFFICE;
import static rescuecore2.standard.entities.StandardEntityURN.REFUGE;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.agent.precompute.PrecomputeData;
import adf.core.component.module.algorithm.Clustering;
import adf.core.component.module.algorithm.PathPlanning;
import adf.core.component.module.complex.Search;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import rescuecore2.standard.entities.Building;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * Persistent region-first search followed by a global unfinished frontier.
 */
public final class CxSearch extends Search {

  private final Set<EntityID> unsearched = new HashSet<>();
  private final Set<EntityID> searched = new HashSet<>();
  private final Map<EntityID, Integer> retryAfter = new HashMap<>();
  private final PathPlanning pathPlanning;
  private final Clustering clustering;
  private EntityID result;
  private boolean initialised;
  private boolean globalMode;

  public CxSearch(
      AgentInfo ai, WorldInfo wi, ScenarioInfo si,
      ModuleManager moduleManager, DevelopData developData) {
    super(ai, wi, si, moduleManager, developData);
    StandardEntityURN type = ai.me().getStandardURN();
    String suffix = type == AMBULANCE_TEAM ? "Ambulance"
        : type == FIRE_BRIGADE ? "Fire" : "Police";
    pathPlanning = moduleManager.getModule(
        "CxSearch.PathPlanning." + suffix,
        "meteor.path.CxSafePathPlanning");
    clustering = moduleManager.getModule(
        "CxSearch.Clustering." + suffix,
        "adf.impl.module.algorithm.KMeansClustering");
    registerModule(pathPlanning);
    registerModule(clustering);
  }

  @Override
  public Search precompute(PrecomputeData precomputeData) {
    super.precompute(precomputeData);
    return this;
  }

  @Override
  public Search resume(PrecomputeData precomputeData) {
    super.resume(precomputeData);
    worldInfo.requestRollback();
    return this;
  }

  @Override
  public Search preparate() {
    super.preparate();
    worldInfo.requestRollback();
    return this;
  }

  @Override
  public Search updateInfo(MessageManager messageManager) {
    super.updateInfo(messageManager);
    if (!initialised) {
      initialiseLocalFrontier();
      initialised = true;
    }
    for (EntityID id : worldInfo.getChanged().getChangedEntities()) {
      // A remote radio update also appears in Changed. Only mark a building
      // searched when this agent is close enough to have perceived it.
      if (worldInfo.getEntity(id) instanceof Building
          && worldInfo.getDistance(agentInfo.getID(), id)
              <= scenarioInfo.getPerceptionLosMaxDistance()) {
        searched.add(id);
        unsearched.remove(id);
        retryAfter.remove(id);
      }
    }
    if (result != null && searched.contains(result)) {
      result = null;
    }
    return this;
  }

  @Override
  public Search calc() {
    result = null;
    if (unsearched.isEmpty() && !globalMode) {
      globalMode = true;
      addGlobalRemainder();
    }
    if (unsearched.isEmpty()) {
      return this;
    }

    List<EntityID> candidates = unsearched.stream()
        .filter(id -> retryAfter.getOrDefault(id, 0)
            <= agentInfo.getTime())
        .sorted(Comparator
            .comparingInt((EntityID id) ->
                worldInfo.getDistance(agentInfo.getPosition(), id))
            .thenComparingInt(EntityID::getValue))
        .limit(16)
        .toList();
    for (EntityID candidate : candidates) {
      pathPlanning.setFrom(agentInfo.getPosition());
      pathPlanning.setDestination(candidate);
      List<EntityID> path = pathPlanning.calc().getResult();
      if (path != null && !path.isEmpty()) {
        result = candidate;
        return this;
      }
      retryAfter.put(candidate, agentInfo.getTime() + 10);
    }

    // Keep unreachable targets for a later retry. Police clearing or new map
    // knowledge may make them reachable; V1 permanently discarded all of them.
    if (!globalMode) {
      globalMode = true;
      addGlobalRemainder();
    }
    return this;
  }

  @Override
  public EntityID getTarget() {
    return result;
  }

  private void initialiseLocalFrontier() {
    int clusterIndex = clustering.getClusterIndex(agentInfo.getID());
    Collection<StandardEntity> entities =
        clustering.getClusterEntities(clusterIndex);
    if (entities != null) {
      for (StandardEntity entity : entities) {
        addIfSearchable(entity);
      }
    }
    if (unsearched.isEmpty()) {
      globalMode = true;
      addGlobalRemainder();
    }
  }

  private void addGlobalRemainder() {
    for (StandardEntity entity : worldInfo.getEntitiesOfType(
        BUILDING, GAS_STATION, AMBULANCE_CENTRE,
        FIRE_STATION, POLICE_OFFICE)) {
      addIfSearchable(entity);
    }
  }

  private void addIfSearchable(StandardEntity entity) {
    if (entity instanceof Building
        && entity.getStandardURN() != REFUGE
        && !searched.contains(entity.getID())) {
      unsearched.add(entity.getID());
    }
  }
}
