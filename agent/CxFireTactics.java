package meteor.agent;

import adf.core.agent.action.Action;
import adf.core.agent.action.common.ActionMove;
import adf.core.agent.action.common.ActionRest;
import adf.core.agent.action.fire.ActionExtinguish;
import adf.core.agent.action.fire.ActionRefill;
import adf.core.agent.action.fire.ActionRescue;
import adf.core.agent.communication.MessageManager;
import adf.core.agent.communication.standard.bundle.information.MessageFireBrigade;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.agent.precompute.PrecomputeData;
import adf.core.component.extaction.ExtAction;
import adf.core.component.module.complex.BuildingDetector;
import adf.core.component.module.complex.HumanDetector;
import adf.core.component.module.complex.Search;
import adf.core.component.tactics.TacticsFireBrigade;
import adf.impl.tactics.utils.MessageTool;
import java.util.List;
import meteor.rescue.CxRescueLedger;
import rescuecore2.standard.entities.FireBrigade;
import rescuecore2.standard.entities.StandardEntityURN;
import rescuecore2.worldmodel.EntityID;

/**
 * Local-server fire tactics: excavate civilians first, then suppress fires
 * threatening civilians, then search.
 */
public final class CxFireTactics extends TacticsFireBrigade {

  private HumanDetector humanDetector;
  private BuildingDetector buildingDetector;
  private Search search;
  private ExtAction fireRescue;
  private ExtAction fireFighting;
  private ExtAction move;
  private MessageTool messageTool;

  @Override
  public void initialize(
      AgentInfo agentInfo, WorldInfo worldInfo, ScenarioInfo scenarioInfo,
      ModuleManager moduleManager, MessageManager messageManager,
      DevelopData developData) {
    messageManager.setChannelSubscriber(moduleManager.getChannelSubscriber(
        "MessageManager.PlatoonChannelSubscriber",
        "adf.impl.module.comm.DefaultChannelSubscriber"));
    messageManager.setMessageCoordinator(moduleManager.getMessageCoordinator(
        "MessageManager.PlatoonMessageCoordinator",
        "adf.impl.module.comm.DefaultMessageCoordinator"));

    worldInfo.indexClass(
        StandardEntityURN.CIVILIAN,
        StandardEntityURN.FIRE_BRIGADE,
        StandardEntityURN.POLICE_FORCE,
        StandardEntityURN.AMBULANCE_TEAM,
        StandardEntityURN.ROAD,
        StandardEntityURN.HYDRANT,
        StandardEntityURN.BLOCKADE,
        StandardEntityURN.BUILDING,
        StandardEntityURN.REFUGE,
        StandardEntityURN.GAS_STATION,
        StandardEntityURN.AMBULANCE_CENTRE,
        StandardEntityURN.FIRE_STATION,
        StandardEntityURN.POLICE_OFFICE);

    messageTool = new MessageTool(scenarioInfo, developData);
    humanDetector = moduleManager.getModule(
        "CxFireTactics.HumanDetector",
        "meteor.rescue.CxHumanDetector");
    buildingDetector = moduleManager.getModule(
        "CxFireTactics.BuildingDetector",
        "meteor.fire.CxBuildingDetector");
    search = moduleManager.getModule(
        "CxFireTactics.Search",
        "meteor.search.CxSearch");
    fireRescue = moduleManager.getExtAction(
        "CxFireTactics.ExtActionFireRescue",
        "adf.impl.extaction.DefaultExtActionFireRescue");
    fireFighting = moduleManager.getExtAction(
        "CxFireTactics.ExtActionFireFighting",
        "adf.impl.extaction.DefaultExtActionFireFighting");
    move = moduleManager.getExtAction(
        "CxFireTactics.ExtActionMove",
        "adf.impl.extaction.DefaultExtActionMove");

    registerModule(humanDetector);
    registerModule(buildingDetector);
    registerModule(search);
    registerModule(fireRescue);
    registerModule(fireFighting);
    registerModule(move);
  }

  @Override
  public void precompute(
      AgentInfo agentInfo, WorldInfo worldInfo, ScenarioInfo scenarioInfo,
      ModuleManager moduleManager, PrecomputeData precomputeData,
      DevelopData developData) {
    modulesPrecompute(precomputeData);
  }

  @Override
  public void resume(
      AgentInfo agentInfo, WorldInfo worldInfo, ScenarioInfo scenarioInfo,
      ModuleManager moduleManager, PrecomputeData precomputeData,
      DevelopData developData) {
    modulesResume(precomputeData);
  }

  @Override
  public void preparate(
      AgentInfo agentInfo, WorldInfo worldInfo, ScenarioInfo scenarioInfo,
      ModuleManager moduleManager, DevelopData developData) {
    modulesPreparate();
  }

  @Override
  public Action think(
      AgentInfo agentInfo, WorldInfo worldInfo, ScenarioInfo scenarioInfo,
      ModuleManager moduleManager, MessageManager messageManager,
      DevelopData developData) {
    messageTool.reflectMessage(
        agentInfo, worldInfo, scenarioInfo, messageManager);
    messageTool.sendRequestMessages(
        agentInfo, worldInfo, scenarioInfo, messageManager);
    messageTool.sendInformationMessages(
        agentInfo, worldInfo, scenarioInfo, messageManager);
    modulesUpdateInfo(messageManager);

    FireBrigade agent = (FireBrigade) agentInfo.me();

    EntityID target = humanDetector.calc().getTarget();
    Action action = fireRescue.setTarget(target).calc().getAction();
    if (action != null) {
      if (action instanceof ActionRescue rescue) {
        CxRescueLedger.recordRescue(rescue.getTarget());
      }
      sendActionMessage(messageManager, agent, action);
      return action;
    }

    target = buildingDetector.calc().getTarget();
    action = fireFighting.setTarget(target).calc().getAction();
    if (action != null) {
      sendActionMessage(messageManager, agent, action);
      return action;
    }

    target = search.calc().getTarget();
    action = move.setTarget(target).calc().getAction();
    if (action != null) {
      sendActionMessage(messageManager, agent, action);
      return action;
    }

    Action rest = new ActionRest();
    sendActionMessage(messageManager, agent, rest);
    return rest;
  }

  private void sendActionMessage(
      MessageManager messageManager, FireBrigade agent, Action action) {
    int actionType = MessageFireBrigade.ACTION_REST;
    EntityID target = agent.getPosition();

    if (action instanceof ActionMove actionMove) {
      actionType = MessageFireBrigade.ACTION_MOVE;
      List<EntityID> path = actionMove.getPath();
      if (!path.isEmpty()) {
        target = path.get(path.size() - 1);
      }
    } else if (action instanceof ActionRescue actionRescue) {
      actionType = MessageFireBrigade.ACTION_RESCUE;
      target = actionRescue.getTarget();
    } else if (action instanceof ActionExtinguish extinguish) {
      actionType = MessageFireBrigade.ACTION_EXTINGUISH;
      target = extinguish.getTarget();
    } else if (action instanceof ActionRefill) {
      actionType = MessageFireBrigade.ACTION_REFILL;
    }

    messageManager.addMessage(
        new MessageFireBrigade(true, agent, actionType, target));
  }
}
