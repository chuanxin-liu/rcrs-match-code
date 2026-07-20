package meteor;

import adf.core.component.tactics.TacticsAmbulanceTeam;
import adf.core.component.tactics.TacticsFireBrigade;
import adf.core.component.tactics.TacticsPoliceForce;
import adf.impl.DefaultLoader;
import meteor.agent.CxAmbulanceTactics;
import meteor.agent.CxFireTactics;
import meteor.agent.CxPoliceTactics;

/**
 * Entry point for the Meteor platoon agents.
 *
 * <p>Meteor V10 is deliberately decentralised. Centre tactics are
 * inherited only to satisfy the loader contract; launch.cfg disables all
 * centre connections.</p>
 */
public final class CxLoader extends DefaultLoader {

  @Override
  public TacticsAmbulanceTeam getTacticsAmbulanceTeam() {
    return new CxAmbulanceTactics();
  }

  @Override
  public TacticsFireBrigade getTacticsFireBrigade() {
    return new CxFireTactics();
  }

  @Override
  public TacticsPoliceForce getTacticsPoliceForce() {
    return new CxPoliceTactics();
  }
}
