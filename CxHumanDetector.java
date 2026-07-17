package meteor;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.module.algorithm.Clustering;
import adf.core.component.module.complex.HumanDetector;
import adf.core.debug.DefaultLogger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import org.apache.log4j.Logger;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/** Local fallback that obeys the same responder limits as the centres. */
public class CxHumanDetector extends HumanDetector {

    private final Clustering clustering;
    private final Logger logger;
    private final int depthPerResponder;
    private final int urgentLifetime;
    private final int maxFireResponders;
    private EntityID result;

    public CxHumanDetector(AgentInfo ai, WorldInfo wi, ScenarioInfo si,
            ModuleManager moduleManager, DevelopData developData) {
        super(ai, wi, si, moduleManager, developData);
        this.logger = DefaultLogger.getLogger(agentInfo.me());
        this.clustering = moduleManager.getModule(
                "CxHumanDetector.Clustering",
                "adf.impl.module.algorithm.KMeansClustering");
        registerModule(this.clustering);
        this.depthPerResponder = Math.max(1, developData.getInteger(
                "CxRescueAllocation.buriednessPerFireBrigade", 15));
        this.urgentLifetime = Math.max(1, developData.getInteger(
                "CxRescueAllocation.urgentLifetime", 30));
        this.maxFireResponders = Math.max(1, developData.getInteger(
                "CxRescueAllocation.maxFireBrigadesPerHuman", 4));
    }

    @Override
    public HumanDetector updateInfo(MessageManager messageManager) {
        super.updateInfo(messageManager);
        return this;
    }

    @Override
    public HumanDetector calc() {
        Human transportHuman = this.agentInfo.someoneOnBoard();
        if (transportHuman != null) {
            this.result = transportHuman.getID();
            return this;
        }
        if (this.result != null) {
            StandardEntity entity = this.worldInfo.getEntity(this.result);
            if (!(entity instanceof Human)
                    || !isEligible((Human) entity)
                    || !isPreferredResponder((Human) entity)) {
                this.result = null;
            }
        }
        if (this.result == null) {
            this.result = calcTarget();
        }
        return this;
    }

    @Override
    public EntityID getTarget() {
        return this.result;
    }

    private EntityID calcTarget() {
        List<Human> targets = getEligibleTargets();
        List<Human> localTargets = filterInCluster(targets);
        if (!localTargets.isEmpty()) {
            targets = localTargets;
        }
        targets.removeIf(target -> !isPreferredResponder(target));
        targets.sort(CxRescueAllocationPolicy.targetComparator()
                .thenComparingInt(target -> CxRescueAllocationPolicy.distance(
                        this.worldInfo, this.agentInfo.me(), target)));
        if (targets.isEmpty()) {
            return null;
        }
        Human selected = targets.get(0);
        this.logger.info("CX_LOCAL_ALLOC role=" + roleName()
                + " time=" + this.agentInfo.getTime()
                + " agent=" + this.agentInfo.getID().getValue()
                + " target=" + selected.getID().getValue()
                + " limit=" + responderLimit(selected));
        return selected.getID();
    }

    private List<Human> getEligibleTargets() {
        Collection<StandardEntity> entities;
        if (isFireBrigade()) {
            entities = this.worldInfo.getEntitiesOfType(
                    StandardEntityURN.CIVILIAN,
                    StandardEntityURN.AMBULANCE_TEAM,
                    StandardEntityURN.FIRE_BRIGADE,
                    StandardEntityURN.POLICE_FORCE);
        } else {
            entities = this.worldInfo.getEntitiesOfType(
                    StandardEntityURN.CIVILIAN);
        }
        List<Human> targets = new ArrayList<>();
        for (StandardEntity entity : entities) {
            if (entity instanceof Human && isEligible((Human) entity)) {
                targets.add((Human) entity);
            }
        }
        return targets;
    }

    private boolean isEligible(Human human) {
        return isFireBrigade()
                ? CxRescueAllocationPolicy.needsFireRescue(this.worldInfo, human)
                : CxRescueAllocationPolicy.needsAmbulance(this.worldInfo, human);
    }

    private boolean isPreferredResponder(Human target) {
        int limit = responderLimit(target);
        StandardEntityURN role = isFireBrigade()
                ? StandardEntityURN.FIRE_BRIGADE
                : StandardEntityURN.AMBULANCE_TEAM;
        List<Human> agents = new ArrayList<>();
        for (StandardEntity entity : this.worldInfo.getEntitiesOfType(role)) {
            if (entity instanceof Human
                    && CxRescueAllocationPolicy.isAvailable((Human) entity)) {
                agents.add((Human) entity);
            }
        }
        agents.sort(Comparator
                .comparingInt((Human agent) -> CxRescueAllocationPolicy.distance(
                        this.worldInfo, agent, target))
                .thenComparingInt(agent -> agent.getID().getValue()));
        for (int i = 0; i < Math.min(limit, agents.size()); i++) {
            if (agents.get(i).getID().equals(this.agentInfo.getID())) {
                return true;
            }
        }
        return false;
    }

    private int responderLimit(Human target) {
        return isFireBrigade()
                ? CxRescueAllocationPolicy.fireResponderCount(target,
                        this.depthPerResponder, this.urgentLifetime,
                        this.maxFireResponders)
                : 1;
    }

    private List<Human> filterInCluster(Collection<? extends Human> entities) {
        int clusterIndex = this.clustering.getClusterIndex(this.agentInfo.getID());
        HashSet<StandardEntity> inCluster = new HashSet<>(
                this.clustering.getClusterEntities(clusterIndex));
        List<Human> result = new ArrayList<>();
        for (Human human : entities) {
            StandardEntity position = this.worldInfo.getPosition(human);
            if (position != null && inCluster.contains(position)) {
                result.add(human);
            }
        }
        return result;
    }

    private boolean isFireBrigade() {
        return this.agentInfo.me().getStandardURN()
                == StandardEntityURN.FIRE_BRIGADE;
    }

    private String roleName() {
        return isFireBrigade() ? "FIRE" : "AMBULANCE";
    }
}
