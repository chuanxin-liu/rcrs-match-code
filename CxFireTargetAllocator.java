package meteor;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.communication.standard.bundle.MessageUtil;
import adf.core.agent.communication.standard.bundle.centralized.MessageReport;
import adf.core.agent.communication.standard.bundle.information.MessageAmbulanceTeam;
import adf.core.agent.communication.standard.bundle.information.MessageCivilian;
import adf.core.agent.communication.standard.bundle.information.MessageFireBrigade;
import adf.core.agent.communication.standard.bundle.information.MessagePoliceForce;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.agent.precompute.PrecomputeData;
import adf.core.component.communication.CommunicationMessage;
import adf.core.component.module.complex.FireTargetAllocator;
import adf.core.debug.DefaultLogger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.log4j.Logger;
import rescuecore2.standard.entities.FireBrigade;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/** Assigns a bounded number of fire brigades according to buriedness. */
public class CxFireTargetAllocator extends FireTargetAllocator {

    private final Map<EntityID, EntityID> assignments = new LinkedHashMap<>();
    private final Map<EntityID, EntityID> lastCommandTarget = new HashMap<>();
    private final Map<EntityID, Integer> lastCommandTime = new HashMap<>();
    private final Map<EntityID, Integer> targetCooldownUntil = new HashMap<>();
    private final Map<EntityID, EntityID> result = new LinkedHashMap<>();
    private final int depthPerResponder;
    private final int urgentLifetime;
    private final int maxResponders;
    private final int resendInterval;
    private final Logger logger;

    public CxFireTargetAllocator(AgentInfo ai, WorldInfo wi,
            ScenarioInfo si, ModuleManager moduleManager,
            DevelopData developData) {
        super(ai, wi, si, moduleManager, developData);
        this.depthPerResponder = Math.max(1, developData.getInteger(
                "CxRescueAllocation.buriednessPerFireBrigade", 15));
        this.urgentLifetime = Math.max(1, developData.getInteger(
                "CxRescueAllocation.urgentLifetime", 30));
        this.maxResponders = Math.max(1, developData.getInteger(
                "CxRescueAllocation.maxFireBrigadesPerHuman", 4));
        this.resendInterval = Math.max(2, developData.getInteger(
                "CxRescueAllocation.commandResendInterval", 8));
        this.logger = DefaultLogger.getLogger(agentInfo.me());
    }

    @Override
    public FireTargetAllocator resume(PrecomputeData precomputeData) {
        super.resume(precomputeData);
        return this;
    }

    @Override
    public FireTargetAllocator preparate() {
        super.preparate();
        return this;
    }

    @Override
    public Map<EntityID, EntityID> getResult() {
        return new LinkedHashMap<>(this.result);
    }

    @Override
    public FireTargetAllocator calc() {
        this.result.clear();
        removeInvalidAssignments();

        List<FireBrigade> freeAgents = getAvailableAgents();
        freeAgents.removeIf(agent -> this.assignments.containsKey(agent.getID()));
        List<Human> targets = getTargets();
        Map<EntityID, Integer> counts = countAssignments();

        for (Human target : targets) {
            int required = CxRescueAllocationPolicy.fireResponderCount(target,
                    this.depthPerResponder, this.urgentLifetime,
                    this.maxResponders);
            int missing = required - counts.getOrDefault(target.getID(), 0);
            while (missing > 0 && !freeAgents.isEmpty()) {
                freeAgents.sort(Comparator
                        .comparingInt((FireBrigade agent) ->
                                CxRescueAllocationPolicy.distance(
                                        this.worldInfo, agent, target))
                        .thenComparingInt(agent -> agent.getID().getValue()));
                FireBrigade selected = freeAgents.remove(0);
                this.assignments.put(selected.getID(), target.getID());
                counts.put(target.getID(),
                        counts.getOrDefault(target.getID(), 0) + 1);
                missing--;
            }
        }

        int time = this.agentInfo.getTime();
        for (Map.Entry<EntityID, EntityID> entry : this.assignments.entrySet()) {
            EntityID agent = entry.getKey();
            EntityID target = entry.getValue();
            boolean changed = !target.equals(this.lastCommandTarget.get(agent));
            boolean due = time - this.lastCommandTime.getOrDefault(
                    agent, Integer.MIN_VALUE / 2) >= this.resendInterval;
            if (changed || due) {
                this.result.put(agent, target);
                this.lastCommandTarget.put(agent, target);
                this.lastCommandTime.put(agent, time);
            }
        }

        int observedMax = 0;
        for (Integer count : counts.values()) {
            observedMax = Math.max(observedMax, count);
        }
        this.logger.info("CX_ALLOC role=FIRE time=" + time
                + " targets=" + targets.size()
                + " active=" + this.assignments.size()
                + " commands=" + this.result.size()
                + " observedMaxPerTarget=" + observedMax
                + " configuredMax=" + this.maxResponders);
        return this;
    }

    @Override
    public FireTargetAllocator updateInfo(MessageManager messageManager) {
        super.updateInfo(messageManager);
        if (this.getCountUpdateInfo() >= 2) {
            return this;
        }
        for (CommunicationMessage message : messageManager.getReceivedMessageList()) {
            if (message instanceof MessageCivilian) {
                MessageUtil.reflectMessage(this.worldInfo, (MessageCivilian) message);
            } else if (message instanceof MessageAmbulanceTeam) {
                MessageUtil.reflectMessage(this.worldInfo,
                        (MessageAmbulanceTeam) message);
            } else if (message instanceof MessageFireBrigade) {
                MessageUtil.reflectMessage(this.worldInfo,
                        (MessageFireBrigade) message);
            } else if (message instanceof MessagePoliceForce) {
                MessageUtil.reflectMessage(this.worldInfo,
                        (MessagePoliceForce) message);
            } else if (message instanceof MessageReport
                    && ((MessageReport) message).isDone()) {
                completeAssignment(((MessageReport) message).getSenderID());
            }
        }
        return this;
    }

    private void removeInvalidAssignments() {
        List<EntityID> removals = new ArrayList<>();
        for (Map.Entry<EntityID, EntityID> entry : this.assignments.entrySet()) {
            StandardEntity agent = this.worldInfo.getEntity(entry.getKey());
            StandardEntity target = this.worldInfo.getEntity(entry.getValue());
            if (!(agent instanceof FireBrigade)
                    || !CxRescueAllocationPolicy.isAvailable((FireBrigade) agent)
                    || !(target instanceof Human)
                    || !CxRescueAllocationPolicy.needsFireRescue(
                            this.worldInfo, (Human) target)) {
                removals.add(entry.getKey());
            }
        }
        removals.forEach(this::clearAssignment);
    }

    private List<FireBrigade> getAvailableAgents() {
        List<FireBrigade> agents = new ArrayList<>();
        for (StandardEntity entity : this.worldInfo.getEntitiesOfType(
                StandardEntityURN.FIRE_BRIGADE)) {
            if (entity instanceof FireBrigade
                    && CxRescueAllocationPolicy.isAvailable((FireBrigade) entity)) {
                agents.add((FireBrigade) entity);
            }
        }
        agents.sort(Comparator.comparingInt(agent -> agent.getID().getValue()));
        return agents;
    }

    private List<Human> getTargets() {
        List<Human> targets = new ArrayList<>();
        for (StandardEntity entity : this.worldInfo.getEntitiesOfType(
                StandardEntityURN.CIVILIAN, StandardEntityURN.AMBULANCE_TEAM,
                StandardEntityURN.FIRE_BRIGADE,
                StandardEntityURN.POLICE_FORCE)) {
            if (entity instanceof Human
                    && CxRescueAllocationPolicy.needsFireRescue(
                            this.worldInfo, (Human) entity)
                    && this.targetCooldownUntil.getOrDefault(entity.getID(), -1)
                            < this.agentInfo.getTime()) {
                targets.add((Human) entity);
            }
        }
        targets.sort(CxRescueAllocationPolicy.targetComparator());
        return targets;
    }

    private Map<EntityID, Integer> countAssignments() {
        Map<EntityID, Integer> counts = new HashMap<>();
        for (EntityID target : this.assignments.values()) {
            counts.put(target, counts.getOrDefault(target, 0) + 1);
        }
        return counts;
    }

    private void clearAssignment(EntityID agent) {
        this.assignments.remove(agent);
        this.lastCommandTarget.remove(agent);
        this.lastCommandTime.remove(agent);
    }

    private void completeAssignment(EntityID agent) {
        EntityID target = this.assignments.get(agent);
        if (target != null) {
            this.targetCooldownUntil.put(target, this.agentInfo.getTime() + 2);
        }
        clearAssignment(agent);
    }
}
