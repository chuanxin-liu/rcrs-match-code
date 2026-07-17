package meteor;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.agent.precompute.PrecomputeData;
import adf.core.component.centralized.CommandPicker;
import adf.core.component.communication.CommunicationMessage;
import adf.core.component.module.complex.TargetAllocator;
import adf.core.component.tactics.TacticsAmbulanceCentre;
import adf.core.debug.WorldViewLauncher;
import java.util.Map;
import rescuecore2.worldmodel.EntityID;

/** Ambulance centre wired entirely to meteor modules. */
public class CxTacticsAmbulanceCentre extends TacticsAmbulanceCentre {

    private TargetAllocator allocator;
    private CommandPicker picker;
    private boolean visualDebug;

    @Override
    public void initialize(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            MessageManager messageManager, DevelopData developData) {
        messageManager.setChannelSubscriber(moduleManager.getChannelSubscriber(
                "MessageManager.CenterChannelSubscriber",
                "adf.impl.module.comm.DefaultChannelSubscriber"));
        messageManager.setMessageCoordinator(moduleManager.getMessageCoordinator(
                "MessageManager.CenterMessageCoordinator",
                "adf.impl.module.comm.DefaultMessageCoordinator"));
        this.allocator = moduleManager.getModule(
                "CxTacticsAmbulanceCentre.TargetAllocator",
                "meteor.CxAmbulanceTargetAllocator");
        this.picker = moduleManager.getCommandPicker(
                "CxTacticsAmbulanceCentre.CommandPicker",
                "adf.impl.centralized.DefaultCommandPickerAmbulance");
        registerModule(this.allocator);
        registerModule(this.picker);
        this.visualDebug = scenarioInfo.isDebugMode()
                && moduleManager.getModuleConfig().getBooleanValue(
                        "VisualDebug", false);
    }

    @Override
    public void think(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            MessageManager messageManager, DevelopData developData) {
        modulesUpdateInfo(messageManager);
        showDebug(agentInfo, worldInfo, scenarioInfo);
        Map<EntityID, EntityID> allocation = this.allocator.calc().getResult();
        for (CommunicationMessage message : this.picker
                .setAllocatorResult(allocation).calc().getResult()) {
            messageManager.addMessage(message);
        }
    }

    @Override
    public void resume(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            PrecomputeData precomputeData, DevelopData developData) {
        modulesResume(precomputeData);
        showDebug(agentInfo, worldInfo, scenarioInfo);
    }

    @Override
    public void preparate(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo, ModuleManager moduleManager,
            DevelopData developData) {
        modulesPreparate();
        showDebug(agentInfo, worldInfo, scenarioInfo);
    }

    private void showDebug(AgentInfo agentInfo, WorldInfo worldInfo,
            ScenarioInfo scenarioInfo) {
        if (this.visualDebug) {
            WorldViewLauncher.getInstance().showTimeStep(
                    agentInfo, worldInfo, scenarioInfo);
        }
    }
}
