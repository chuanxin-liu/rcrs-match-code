package meteor.fire;

import static rescuecore2.standard.entities.StandardEntityURN.FIRE_BRIGADE;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.module.complex.BuildingDetector;
import java.util.List;
import java.util.Map;
import meteor.allocation.CxAllocation;
import meteor.model.CxWorldModel;
import meteor.task.CxTask;
import rescuecore2.standard.entities.Human;
import rescuecore2.worldmodel.EntityID;

/**
 * Selects fires by their threat to civilians and rescue infrastructure.
 */
public final class CxBuildingDetector extends BuildingDetector {

  private final CxWorldModel model;
  private EntityID result;

  public CxBuildingDetector(
      AgentInfo ai, WorldInfo wi, ScenarioInfo si,
      ModuleManager moduleManager, DevelopData developData) {
    super(ai, wi, si, moduleManager, developData);
    model = new CxWorldModel(ai, wi);
  }

  @Override
  public BuildingDetector updateInfo(MessageManager messageManager) {
    super.updateInfo(messageManager);
    return this;
  }

  @Override
  public BuildingDetector calc() {
    List<Human> firefighters = model.activeAgents(FIRE_BRIGADE);

    List<CxTask> rescueTasks = model.civilianTasks(FIRE_BRIGADE);
    List<CxTask> tasks = new java.util.ArrayList<>(rescueTasks);
    int fireLimit = rescueTasks.isEmpty()
        ? firefighters.size()
        : Math.max(2, firefighters.size() / 10);
    tasks.addAll(CxFireTaskPlanner.build(
        worldInfo, model, rescueTasks, fireLimit));
    Map<EntityID, EntityID> assignments =
        CxAllocation.assign(worldInfo, firefighters, tasks);
    result = assignments.get(agentInfo.getID());
    if (!(worldInfo.getEntity(result)
        instanceof rescuecore2.standard.entities.Building)) {
      result = null;
    }
    return this;
  }

  @Override
  public EntityID getTarget() {
    return result;
  }

}
