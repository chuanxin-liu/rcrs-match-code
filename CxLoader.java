package meteor;

import adf.core.component.AbstractLoader;
import adf.core.component.tactics.TacticsAmbulanceCentre;
import adf.core.component.tactics.TacticsAmbulanceTeam;
import adf.core.component.tactics.TacticsFireBrigade;
import adf.core.component.tactics.TacticsFireStation;
import adf.core.component.tactics.TacticsPoliceForce;
import adf.core.component.tactics.TacticsPoliceOffice;
import adf.impl.tactics.DefaultTacticsAmbulanceCentre;
import adf.impl.tactics.DefaultTacticsAmbulanceTeam;
import adf.impl.tactics.DefaultTacticsFireBrigade;
import adf.impl.tactics.DefaultTacticsFireStation;
import adf.impl.tactics.DefaultTacticsPoliceOffice;

import meteor.CxIdleTactics.IdleAmbulanceTeam;
import meteor.CxIdleTactics.IdleFireBrigade;

/**
 * 自定义 Loader：警察用自己的 CxTacticsPoliceForce，其他原地不动。
 */
public class CxLoader extends AbstractLoader {

    @Override
    public TacticsAmbulanceTeam getTacticsAmbulanceTeam() {
        return new IdleAmbulanceTeam();
    }

    @Override
    public TacticsFireBrigade getTacticsFireBrigade() {
        return new IdleFireBrigade();
    }

    @Override
    public TacticsPoliceForce getTacticsPoliceForce() {
        return new CxTacticsPoliceForce();  // ← 你自己的警察
    }

    @Override
    public TacticsAmbulanceCentre getTacticsAmbulanceCentre() {
        return new DefaultTacticsAmbulanceCentre();
    }

    @Override
    public TacticsFireStation getTacticsFireStation() {
        return new DefaultTacticsFireStation();
    }

    @Override
    public TacticsPoliceOffice getTacticsPoliceOffice() {
        return new DefaultTacticsPoliceOffice();
    }
}
