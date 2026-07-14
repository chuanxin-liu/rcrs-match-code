package meteor;

import adf.core.agent.action.Action;
import adf.core.agent.action.common.ActionMove;
import adf.core.agent.action.common.ActionRest;
import adf.core.agent.action.police.ActionClear;
import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.agent.precompute.PrecomputeData;
import adf.core.component.extaction.ExtAction;
import adf.core.component.module.complex.RoadDetector;
import adf.core.component.module.complex.Search;
import adf.core.component.tactics.TacticsPoliceForce;
import rescuecore2.standard.entities.Blockade;
import rescuecore2.standard.entities.PoliceForce;
import rescuecore2.standard.entities.Road;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * 最简单的警察策略：
 *   1. 脚下有路障 → 清
 *   2. RoadDetector 找最近堵塞路 → 过去 → 清
 *   3. 没路障 → Search 探索
 */
public class CxTacticsPoliceForce extends TacticsPoliceForce {

    private RoadDetector roadDetector;
    private Search search;
    private ExtAction actionExtClear;
    private ExtAction actionExtMove;

    @Override
    public void initialize(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            MessageManager messageManager, DevelopData developData) {

        messageManager.setChannelSubscriber(
                moduleManager.getChannelSubscriber(
                        "MessageManager.PlatoonChannelSubscriber",
                        "adf.impl.module.comm.DefaultChannelSubscriber"));
        messageManager.setMessageCoordinator(
                moduleManager.getMessageCoordinator(
                        "MessageManager.PlatoonMessageCoordinator",
                        "adf.impl.module.comm.DefaultMessageCoordinator"));

        worldInfo.indexClass(StandardEntityURN.ROAD, StandardEntityURN.BLOCKADE);

        this.roadDetector = moduleManager.getModule(
                "CxTacticsPoliceForce.RoadDetector",
                "meteor.CxRoadDetector");
        this.search = moduleManager.getModule(
                "CxTacticsPoliceForce.Search",
                "adf.impl.module.complex.DefaultSearch");
        this.actionExtClear = moduleManager.getExtAction(
                "CxTacticsPoliceForce.ExtActionClear",
                "adf.impl.extaction.DefaultExtActionClear");
        this.actionExtMove = moduleManager.getExtAction(
                "CxTacticsPoliceForce.ExtActionMove",
                "adf.impl.extaction.DefaultExtActionMove");

        registerModule(this.roadDetector);
        registerModule(this.search);
        registerModule(this.actionExtClear);
        registerModule(this.actionExtMove);
    }

    @Override
    public Action think(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            MessageManager messageManager, DevelopData developData) {

        modulesUpdateInfo(messageManager);
        PoliceForce me = (PoliceForce) agentInfo.me();

        // 1. 死了 → 休息
        if (me.isHPDefined() && me.getHP() <= 0) {
            return new ActionRest();
        }

        // 2. 脚下路上有路障 → 直接清
        StandardEntity pos = worldInfo.getPosition(me);
        if (pos instanceof Road) {
            Road road = (Road) pos;
            if (road.isBlockadesDefined() && !road.getBlockades().isEmpty()) {
                for (EntityID bid : road.getBlockades()) {
                    Blockade b = (Blockade) worldInfo.getEntity(bid);
                    if (b != null && b.isRepairCostDefined() && b.getRepairCost() > 0) {
                        return new ActionClear(b);
                    }
                }
            }
        }

        // 3. RoadDetector 找目标 → ExtActionClear 处理
        EntityID target = this.roadDetector.calc().getTarget();
        if (target != null) {
            Action action = this.actionExtClear.setTarget(target).calc().getAction();
            if (action != null) {
                return action;
            }
        }

        // 4. 无路障 → Search 探索
        target = this.search.calc().getTarget();
        if (target != null) {
            Action action = this.actionExtMove.setTarget(target).calc().getAction();
            if (action != null) {
                return action;
            }
        }

        // 5. 无事可做 → 休息
        return new ActionRest();
    }

    @Override
    public void precompute(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            PrecomputeData precomputeData, DevelopData developData) {
        modulesPrecompute(precomputeData);
    }

    @Override
    public void resume(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            PrecomputeData precomputeData, DevelopData developData) {
        modulesResume(precomputeData);
    }

    @Override
    public void preparate(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            DevelopData developData) {
        modulesPreparate();
    }
}
