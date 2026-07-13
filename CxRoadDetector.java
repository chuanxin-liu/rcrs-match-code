package meteor;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.List;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.agent.precompute.PrecomputeData;
import adf.core.component.module.algorithm.PathPlanning;
import adf.core.component.module.complex.RoadDetector;
import rescuecore2.standard.entities.Blockade;
import rescuecore2.standard.entities.Road;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * 优化版路障检测器：找最近的有路障的道路。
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
        this.result = null;
    }

    @Override
    public RoadDetector calc() {
        this.result = null;
        EntityID myPos = this.agentInfo.getPosition();

        // 1. 如果当前就在堵塞道路上 → 直接原地开工
        StandardEntity posEntity = this.worldInfo.getEntity(myPos);
        if (posEntity instanceof Road && hasBlockades((Road) posEntity)) {
            this.result = myPos;
            return this;
        }

        // 2. 收集目标道路（策略：优先收集视野内变化过的，如果没有再扫全图，兼顾性能和视线）
        Collection<EntityID> blockedRoads = new HashSet<>();
        
        // 优先看视野内（智能体感知变化集）
        for (EntityID id : this.worldInfo.getChanged().getChangedEntities()) {
            StandardEntity e = this.worldInfo.getEntity(id);
            if (e instanceof Road && hasBlockades((Road) e)) {
                blockedRoads.add(id);
            }
        }

        // 如果视野内没有，才去全图捞（保证保底有活干）
        if (blockedRoads.isEmpty()) {
            for (StandardEntity e : this.worldInfo.getEntitiesOfType(StandardEntityURN.ROAD)) {
                Road road = (Road) e;
                if (hasBlockades(road)) {
                    blockedRoads.add(road.getID());
                }
            }
        }

        // 3. 计算多终点路径，并进行安全落点判定
        if (!blockedRoads.isEmpty()) {
            this.pathPlanning.setFrom(myPos);
            this.pathPlanning.setDestination(blockedRoads);
            List<EntityID> path = this.pathPlanning.calc().getResult();
            
            if (path != null && !path.isEmpty()) {
                EntityID lastNode = path.get(path.size() - 1);
                // 核心安全校验：确保路径的终点确实在我们的目标库里，避免死胡同截断导致误判
                if (blockedRoads.contains(lastNode)) {
                    this.result = lastNode;
                } else {
                    // 如果被截断了，退而求其次，在路径中从后往前找第一个真正有路障的节点
                    for (int i = path.size() - 1; i >= 0; i--) {
                        EntityID node = path.get(i);
                        if (blockedRoads.contains(node)) {
                            this.result = node;
                            break;
                        }
                    }
                }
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

    @Override
    public RoadDetector updateInfo(MessageManager messageManager) {
        super.updateInfo(messageManager);
        if (this.getCountUpdateInfo() >= 2) return this;
        
        if (this.result != null) {
            StandardEntity entity = this.worldInfo.getEntity(this.result);
            // 防御性增强：实体为空或者不是路，或者路障清完了，就重置
            if (entity == null || !(entity instanceof Road) || !hasBlockades((Road) entity)) {
                this.result = null;
            }
        }
        return this;
    }

    @Override
    public RoadDetector precompute(PrecomputeData precomputeData) {
        super.precompute(precomputeData);
        return this;
    }

    @Override
    public RoadDetector resume(PrecomputeData precomputeData) {
        super.resume(precomputeData);
        return this;
    }

    @Override
    public RoadDetector preparate() {
        super.preparate();
        return this;
    }
}