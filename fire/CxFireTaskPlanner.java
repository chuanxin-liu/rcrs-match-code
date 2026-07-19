package meteor.fire;

import static rescuecore2.standard.entities.StandardEntityURN.AMBULANCE_CENTRE;
import static rescuecore2.standard.entities.StandardEntityURN.BUILDING;
import static rescuecore2.standard.entities.StandardEntityURN.FIRE_STATION;
import static rescuecore2.standard.entities.StandardEntityURN.GAS_STATION;
import static rescuecore2.standard.entities.StandardEntityURN.POLICE_OFFICE;
import static rescuecore2.standard.entities.StandardEntityURN.REFUGE;

import adf.core.agent.info.WorldInfo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import meteor.allocation.CxAllocation;
import meteor.model.CxWorldModel;
import meteor.task.CxTask;
import rescuecore2.standard.entities.Building;
import rescuecore2.standard.entities.StandardEntity;

/**
 * Creates fire tasks on the same utility scale as civilian excavation tasks.
 */
public final class CxFireTaskPlanner {

  private static final int THREAT_RADIUS = 60000;

  private CxFireTaskPlanner() {}

  public static List<CxTask> build(
      WorldInfo worldInfo, CxWorldModel model,
      List<CxTask> rescueTasks, int firefighterLimit) {
    List<CxTask> fires = new ArrayList<>();
    for (StandardEntity entity : worldInfo.getEntitiesOfType(
        BUILDING, GAS_STATION, AMBULANCE_CENTRE,
        FIRE_STATION, POLICE_OFFICE, REFUGE)) {
      if (!(entity instanceof Building building) || !building.isOnFire()) {
        continue;
      }
      double threat = model.civilianThreat(building, THREAT_RADIUS);
      double utility = fireUtility(worldInfo, building, threat);
      int slots = fireSlots(building, threat);
      fires.add(new CxTask(
          building.getID(), building.getID(), utility, slots));
    }
    fires = new ArrayList<>(limitFireTasks(
        fires, firefighterLimit));

    // Preserve at least one firefighting assignment whenever a live fire
    // threatens civilians or a refuge. Otherwise excavation could consume the
    // whole brigade and allow an exponential score loss later.
    CxTask protectedFire = fires.stream()
        .filter(task -> task.utility() >= 900_000.0)
        .max(Comparator.comparingDouble(CxTask::utility))
        .orElse(null);
    if (protectedFire != null && !rescueTasks.isEmpty()) {
      double rescueCeiling = rescueTasks.stream()
          .mapToDouble(CxTask::utility).max().orElse(0.0);
      if (protectedFire.utility() <= rescueCeiling) {
        fires.remove(protectedFire);
        fires.add(new CxTask(
            protectedFire.target(), protectedFire.location(),
            rescueCeiling + 1.0, Math.max(1, protectedFire.slots())));
      }
    }
    return fires;
  }

  /**
   * Caps simultaneous fire suppression while civilians still need excavation.
   */
  public static List<CxTask> limitFireTasks(
      List<CxTask> input, int firefighterLimit) {
    int remaining = Math.max(0, firefighterLimit);
    List<CxTask> ordered = input.stream()
        .filter(task -> Double.isFinite(task.utility()))
        .sorted(Comparator
            .comparingDouble(CxTask::utility).reversed()
            .thenComparingInt(task -> task.target().getValue()))
        .toList();
    List<CxTask> result = new ArrayList<>();
    for (CxTask task : ordered) {
      if (remaining == 0) {
        break;
      }
      int slots = Math.min(task.slots(), remaining);
      if (slots > 0) {
        result.add(new CxTask(
            task.target(), task.location(), task.utility(), slots));
        remaining -= slots;
      }
    }
    return result;
  }

  private static double fireUtility(
      WorldInfo worldInfo, Building building, double civilianThreat) {
    int fieryness = building.isFierynessDefined()
        ? building.getFieryness() : 1;
    double stage = switch (fieryness) {
      case 1 -> 500_000.0;
      case 2 -> 650_000.0;
      case 3 -> 120_000.0;
      default -> 50_000.0;
    };
    double temperature = building.isTemperatureDefined()
        ? Math.min(300_000.0, building.getTemperature() * 300.0)
        : 0.0;
    double infrastructure = building.getStandardURN() == GAS_STATION
        ? 400_000.0 : 0.0;
    if (building.getStandardURN() == REFUGE) {
      infrastructure += 800_000.0;
    }
    for (StandardEntity refuge : worldInfo.getEntitiesOfType(REFUGE)) {
      int distance = CxAllocation.safeDistance(
          worldInfo, building.getID(), refuge.getID());
      if (distance < THREAT_RADIUS) {
        infrastructure = Math.max(infrastructure,
            350_000.0 * (THREAT_RADIUS - distance) / THREAT_RADIUS);
      }
    }
    return civilianThreat + stage + temperature + infrastructure
        + building.getNeighbours().size() * 15_000.0;
  }

  private static int fireSlots(
      Building building, double civilianThreat) {
    int fieryness = building.isFierynessDefined()
        ? building.getFieryness() : 1;
    int slots = fieryness == 2 ? 2 : 1;
    if (civilianThreat >= 1_000_000.0) {
      slots++;
    }
    return Math.min(3, slots);
  }
}
