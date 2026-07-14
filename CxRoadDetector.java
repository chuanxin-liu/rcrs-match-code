package meteor;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;

import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.module.algorithm.PathPlanning;
import adf.core.component.module.complex.RoadDetector;
import rescuecore2.standard.entities.Blockade;
import rescuecore2.standard.entities.Road;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * 最简单的路障检测器：找最近的有路障的道路。
 */
public class CxRoadDetector extends RoadDetector {

    private PathPlanning pathPlanning;
    private EntityID result;

    public CxRoadDetector(AgentInfo ai, WorldInfo wi, ScenarioInfo si,
            ModuleManager moduleManager, DevelopData developData) {
        super(ai, wi, si, moduleManager, developData);
        this.pathPlanning = moduleManager.getModule(
                "CxRoadDetector.PathPlanning",
                "adf.impl.module.algorithm.DijkstraPathPlanning");
        registerModule(this.pathPlanning);
    }

    @Override
    public RoadDetector calc() {
        this.result = null;
        EntityID myPos = this.agentInfo.getPosition();

        // 收集所有堵塞道路
        Collection<EntityID> blockedRoads = new HashSet<>();
        for (StandardEntity e : this.worldInfo.getEntitiesOfType(
                StandardEntityURN.ROAD)) {
            Road road = (Road) e;
            if (hasBlockades(road)) {
                blockedRoads.add(road.getID());
            }
        }

        // Dijkstra 找最近的
        if (!blockedRoads.isEmpty()) {
            this.pathPlanning.setFrom(myPos);
            this.pathPlanning.setDestination(blockedRoads);
            List<EntityID> path = this.pathPlanning.calc().getResult();
            if (path != null && !path.isEmpty()) {
                this.result = path.get(path.size() - 1);
            }
        }
        return this;
    }

    private boolean hasBlockades(Road road) {
        if (!road.isBlockadesDefined()) {
            return false;
        }
        for (EntityID bid : road.getBlockades()) {
            Blockade b = (Blockade) this.worldInfo.getEntity(bid);
            if (b != null && b.isRepairCostDefined() && b.getRepairCost() > 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public EntityID getTarget() {
        return this.result;
    }
}
