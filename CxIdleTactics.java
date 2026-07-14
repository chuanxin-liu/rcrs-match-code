package meteor;

import adf.core.agent.action.Action;
import adf.core.agent.action.common.ActionRest;
import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.agent.precompute.PrecomputeData;
import adf.core.component.tactics.TacticsAmbulanceTeam;
import adf.core.component.tactics.TacticsFireBrigade;

/**
 * 空闲策略：原地不动，只发 Rest。
 */
public class CxIdleTactics {

    public static class IdleFireBrigade extends TacticsFireBrigade {
        @Override
        public void initialize(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, MessageManager mm, DevelopData d) {}
        @Override
        public Action think(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, MessageManager mm, DevelopData d) {
            return new ActionRest();
        }
        @Override
        public void precompute(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, PrecomputeData p, DevelopData d) {}
        @Override
        public void resume(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, PrecomputeData p, DevelopData d) {}
        @Override
        public void preparate(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, DevelopData d) {}
    }

    public static class IdleAmbulanceTeam extends TacticsAmbulanceTeam {
        @Override
        public void initialize(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, MessageManager mm, DevelopData d) {}
        @Override
        public Action think(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, MessageManager mm, DevelopData d) {
            return new ActionRest();
        }
        @Override
        public void precompute(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, PrecomputeData p, DevelopData d) {}
        @Override
        public void resume(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, PrecomputeData p, DevelopData d) {}
        @Override
        public void preparate(AgentInfo a, WorldInfo w, ScenarioInfo s, ModuleManager m, DevelopData d) {}
    }
}
