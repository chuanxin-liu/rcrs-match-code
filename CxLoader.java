package meteor;

import adf.core.component.AbstractLoader;
import adf.core.component.tactics.TacticsAmbulanceCentre;
import adf.core.component.tactics.TacticsAmbulanceTeam;
import adf.core.component.tactics.TacticsFireBrigade;
import adf.core.component.tactics.TacticsFireStation;
import adf.core.component.tactics.TacticsPoliceForce;
import adf.core.component.tactics.TacticsPoliceOffice;
import adf.impl.tactics.DefaultTacticsPoliceOffice;
import adf.impl.tactics.DefaultTacticsPoliceForce;
/**
 * Full-team loader. Rescue allocation is implemented in meteor; police keeps
 * the proven custom road and clearing modules.
 */
public class CxLoader extends AbstractLoader {

    @Override
    public TacticsAmbulanceTeam getTacticsAmbulanceTeam() {
        return new CxTacticsAmbulanceTeam();
    }

    @Override
    public TacticsFireBrigade getTacticsFireBrigade() {
        return new CxTacticsFireBrigade();
    }

    @Override
    public TacticsPoliceForce getTacticsPoliceForce() {
        return new DefaultTacticsPoliceForce();
    }

    @Override
    public TacticsAmbulanceCentre getTacticsAmbulanceCentre() {
        return new CxTacticsAmbulanceCentre();
    }

    @Override
    public TacticsFireStation getTacticsFireStation() {
        return new CxTacticsFireStation();
    }

    @Override
    public TacticsPoliceOffice getTacticsPoliceOffice() {
        return new DefaultTacticsPoliceOffice();
    }
}
