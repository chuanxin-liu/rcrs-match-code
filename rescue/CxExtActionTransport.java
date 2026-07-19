package meteor.rescue;

import adf.core.agent.action.common.ActionRest;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.extaction.ExtAction;
import adf.impl.extaction.DefaultExtActionTransport;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.worldmodel.EntityID;

/**
 * Adds an ambulance rendezvous state to the standard transport lifecycle.
 *
 * <p>An ambulance assigned to a still-buried civilian travels to the pickup
 * building and waits there. The stock action returned {@code null} on arrival,
 * causing tactics to abandon the target and start searching.</p>
 */
public final class CxExtActionTransport
    extends DefaultExtActionTransport {

  private EntityID meteorTarget;

  public CxExtActionTransport(
      AgentInfo agentInfo, WorldInfo worldInfo,
      ScenarioInfo scenarioInfo, ModuleManager moduleManager,
      DevelopData developData) {
    super(agentInfo, worldInfo, scenarioInfo, moduleManager, developData);
  }

  @Override
  public ExtAction setTarget(EntityID target) {
    meteorTarget = target;
    return super.setTarget(target);
  }

  @Override
  public ExtAction calc() {
    super.calc();
    if (getAction() != null || meteorTarget == null
        || agentInfo.someoneOnBoard() != null) {
      return this;
    }
    StandardEntity entity = worldInfo.getEntity(meteorTarget);
    if (entity instanceof Human human
        && human.isPositionDefined()
        && human.isBuriednessDefined()
        && human.getBuriedness() > 0
        && agentInfo.getPosition().equals(human.getPosition())) {
      result = new ActionRest();
    }
    return this;
  }
}
