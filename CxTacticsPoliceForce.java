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
 * 自定义警察策略：找有路障的道路 → 移动过去 → 清障。
 * 
 * 逻辑：
 *   1. 用 RoadDetector 找目标道路
 *   2. 用 ExtActionClear 生成清障动作
 *   3. 没目标时用 Search + Move 探索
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

        // 通信模块（照搬默认的）
        messageManager.setChannelSubscriber(
                moduleManager.getChannelSubscriber(
                        "MessageManager.PlatoonChannelSubscriber",
                        "adf.impl.module.comm.DefaultChannelSubscriber"));
        messageManager.setMessageCoordinator(
                moduleManager.getMessageCoordinator(
                        "MessageManager.PlatoonMessageCoordinator",
                        "adf.impl.module.comm.DefaultMessageCoordinator"));

        // 索引实体类型（让 worldInfo 能快速查找）
        worldInfo.indexClass(StandardEntityURN.ROAD,
                StandardEntityURN.BLOCKADE);

        // 加载模块：路障检测器、搜索器、清障动作、移动动作
        this.roadDetector = moduleManager.getModule(
                "CxTacticsPoliceForce.RoadDetector",
                "adf.impl.module.complex.DefaultRoadDetector");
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

        // ===== 1. 更新所有模块 =====
        modulesUpdateInfo(messageManager);

        PoliceForce me = (PoliceForce) agentInfo.me();

        // ===== 2. 死了 → 休息 =====
        if (me.isHPDefined() && me.getHP() <= 0) {
            return new ActionRest();
        }

        // ===== 3. 强力就地清障（打破 Move 卡死循环） =====
        StandardEntity position = worldInfo.getPosition(me);
        if (position != null && position instanceof Road) {
            Road currentRoad = (Road) position;
            if (currentRoad.isBlockadesDefined() && !currentRoad.getBlockades().isEmpty()) {
                // 让官方组件生成动作
                Action clearAction = this.actionExtClear.setTarget(currentRoad.getID()).calc().getAction();

                // 如果官方组件想让你移动（说明距离不够），用 AKClearArea 绕开距离检查
                if (clearAction != null && clearAction.getClass() == ActionMove.class) {
                    for (EntityID bid : currentRoad.getBlockades()) {
                        Blockade b = (Blockade) worldInfo.getEntity(bid);
                        if (b != null) {
                            return new ActionClear(b.getX(), b.getY(), b);  // AKClearArea，不校验距离
                        }
                    }
                }

                if (clearAction != null) {
                    return clearAction;
                }
            }
        }

        // ===== 4. RoadDetector 找目标 → ExtActionClear 生成动作 =====
        EntityID target = this.roadDetector.calc().getTarget();
        if (target != null) {
            Action action = this.actionExtClear.setTarget(target).calc().getAction();
            if (action != null) {
                return action;
            }
        }

        // ===== 5. 没有路障目标 → Search 探索 → Move =====
        target = this.search.calc().getTarget();
        if (target != null) {
            Action action = this.actionExtMove.setTarget(target).calc().getAction();
            if (action != null) {
                return action;
            }
        }

        // ===== 6. 没有可做的事情 → 休息 =====
        return new ActionRest();
    }

    // ========== 以下方法是框架要求必须实现的空壳 ==========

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
