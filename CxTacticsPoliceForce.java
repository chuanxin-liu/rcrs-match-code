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

    // 卡死检测
    private EntityID lastPosition = null;
    private int stuckCount = 0;
    private static final int STUCK_THRESHOLD = 5;

    // ExtActionClear 检测：上次清障是否有效
    private EntityID lastClearedBlockade = null;
    private int lastClearedCost = -1;

    // 兜底清障：记录上次清的顶点
    private EntityID lastClearedFallback = null;
    private int lastClearedFallbackCost = -1;
    private int apexIndex = 0;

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

        // ===== 3. 卡死检测 =====
        EntityID myPos = me.getPosition();
        if (myPos.equals(this.lastPosition)) {
            this.stuckCount++;
        } else {
            this.stuckCount = 0;
            this.lastPosition = myPos;
        }

        System.out.println("[CxTacticsPoliceForce] t=" + agentInfo.getTime()
            + " pos=" + myPos + " stuck=" + stuckCount);

        if (this.stuckCount >= STUCK_THRESHOLD) {
            this.stuckCount = 0;
            return new ActionClear(me.getX(), me.getY());
        }

        // ===== 4. 路上有路障 → ExtActionClear 优先，卡住则兜底 =====
        StandardEntity pos = worldInfo.getPosition(me);
        if (pos instanceof Road) {
            Road road = (Road) pos;
            if (road.isBlockadesDefined() && !road.getBlockades().isEmpty()) {
                // 如果这条路已经试过太多方向无效，直接放弃步骤4，走步骤5找新目标
                if (this.apexIndex > 30) {
                    System.out.println("  [skip] road=" + road.getID() + " give up, try other roads");
                    this.apexIndex = 0;
                } else {
                    // 找第一个有效路障
                    boolean clearStuck = false;
                    for (EntityID bid : road.getBlockades()) {
                        Blockade b = (Blockade) worldInfo.getEntity(bid);
                        if (b != null && b.isRepairCostDefined() && b.getRepairCost() > 0) {
                            if (bid.equals(this.lastClearedBlockade) && b.getRepairCost() == this.lastClearedCost) {
                                clearStuck = true;
                            }
                            this.lastClearedBlockade = bid;
                            this.lastClearedCost = b.getRepairCost();
                            break;
                        }
                    }

                    // ExtActionClear：ActionMove卡住 或 上次ActionClear没效果 → 拒绝
                    Action action = this.actionExtClear.setTarget(road.getID()).calc().getAction();
                    boolean skip = (action instanceof ActionMove && this.stuckCount > 2) || (action instanceof ActionClear && clearStuck);
                    if (action != null && !skip) {
                        System.out.println("  [clear-ext] action=" + action.getClass().getSimpleName());
                        return action;
                    }

                    // 兜底：向顶点方向延伸发光束
                    for (EntityID bid : road.getBlockades()) {
                        Blockade b = (Blockade) worldInfo.getEntity(bid);
                        if (b != null && b.isRepairCostDefined() && b.getRepairCost() > 0
                                && b.isApexesDefined()) {
                            int cost = b.getRepairCost();
                            if (bid.equals(this.lastClearedFallback) && cost == this.lastClearedFallbackCost) {
                                this.apexIndex++;
                            } else {
                                this.apexIndex = 0;
                            }
                            this.lastClearedFallback = bid;
                            this.lastClearedFallbackCost = cost;
                            int[] apexes = b.getApexes();
                            if (apexes.length >= 2) {
                                int idx = (this.apexIndex * 2) % apexes.length;
                                double dx = apexes[idx] - me.getX();
                                double dy = apexes[idx + 1] - me.getY();
                                double dist = Math.sqrt(dx * dx + dy * dy);
                                if (dist > 0) {
                                    double scale = (dist + 20000) / dist;
                                    int farX = (int) (me.getX() + dx * scale);
                                    int farY = (int) (me.getY() + dy * scale);
                                    System.out.println("  [clear-fb] bid=" + bid + " cost=" + cost
                                            + " apexIdx=" + apexIndex);
                                    return new ActionClear(farX, farY);
                                }
                            }
                        }
                    }
                    this.lastClearedFallback = null;
                    this.lastClearedFallbackCost = -1;
                }
            }
        } else if (pos != null) {
            System.out.println("  [pos] " + pos.getStandardURN());
        }

        // ===== 5. RoadDetector 找目标 → ExtActionClear 生成动作 =====
        EntityID target = this.roadDetector.calc().getTarget();
        if (target != null) {
            Action action = this.actionExtClear.setTarget(target).calc().getAction();
            if (action != null) {
                System.out.println("  [RoadDetector] target=" + target + " action=" + action.getClass().getSimpleName());
                 return action;
             }
         } else {
             System.out.println("  [RoadDetector] no target");
        }

        // ===== 5. 没有路障目标 → Search 探索 → Move =====
        target = this.search.calc().getTarget();
        if (target != null) {
            Action action = this.actionExtMove.setTarget(target).calc().getAction();
            if (action != null) {
                return action;
            }
        }

        // ===== 7. 没有可做的事情 → 休息 =====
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
