package meteor;

import adf.core.agent.info.WorldInfo;
import java.util.Comparator;
import rescuecore2.standard.entities.Human;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.standard.entities.StandardEntityURN;

/** Shared rescue limits and priorities for centres and platoon agents. */
final class CxRescueAllocationPolicy {

    private static final int UNKNOWN_LIFETIME = 1000000;

    private CxRescueAllocationPolicy() {
    }

    static boolean needsAmbulance(WorldInfo worldInfo, Human human) {
        if (!isAliveAndPositioned(human)
                || human.getStandardURN() != StandardEntityURN.CIVILIAN
                || !human.isDamageDefined() || human.getDamage() <= 0) {
            return false;
        }
        StandardEntity position = worldInfo.getPosition(human);
        if (position == null) {
            return false;
        }
        StandardEntityURN urn = position.getStandardURN();
        return urn != StandardEntityURN.REFUGE
                && urn != StandardEntityURN.AMBULANCE_TEAM;
    }

    static boolean needsFireRescue(WorldInfo worldInfo, Human human) {
        if (!isAliveAndPositioned(human)
                || !human.isBuriednessDefined() || human.getBuriedness() <= 0) {
            return false;
        }
        StandardEntity position = worldInfo.getPosition(human);
        if (position == null) {
            return false;
        }
        StandardEntityURN urn = position.getStandardURN();
        return urn != StandardEntityURN.REFUGE
                && urn != StandardEntityURN.AMBULANCE_TEAM;
    }

    static boolean isAvailable(Human agent) {
        return isAliveAndPositioned(agent)
                && (!agent.isBuriednessDefined() || agent.getBuriedness() == 0);
    }

    static int fireResponderCount(Human human, int depthPerResponder,
            int urgentLifetime, int maxResponders) {
        if (!human.isBuriednessDefined() || human.getBuriedness() <= 0) {
            return 0;
        }
        int depth = Math.max(1, depthPerResponder);
        int required = (human.getBuriedness() + depth - 1) / depth;
        if (estimatedLifetime(human) <= urgentLifetime) {
            required++;
        }
        return Math.max(1, Math.min(Math.max(1, maxResponders), required));
    }

    static Comparator<Human> targetComparator() {
        return Comparator
                .comparingInt(CxRescueAllocationPolicy::rolePriority)
                .thenComparingInt(CxRescueAllocationPolicy::estimatedLifetime)
                .thenComparing(Comparator.comparingInt(
                        CxRescueAllocationPolicy::buriedness).reversed())
                .thenComparingInt(human -> human.getID().getValue());
    }

    static int distance(WorldInfo worldInfo, StandardEntity from,
            StandardEntity to) {
        int distance = worldInfo.getDistance(from, to);
        return distance < 0 ? Integer.MAX_VALUE : distance;
    }

    private static boolean isAliveAndPositioned(Human human) {
        return human != null && human.isHPDefined() && human.getHP() > 0
                && human.isPositionDefined();
    }

    private static int rolePriority(Human human) {
        return human.getStandardURN() == StandardEntityURN.CIVILIAN ? 1 : 0;
    }

    private static int estimatedLifetime(Human human) {
        if (!human.isHPDefined() || !human.isDamageDefined()
                || human.getDamage() <= 0) {
            return UNKNOWN_LIFETIME;
        }
        return Math.max(0, human.getHP() / human.getDamage());
    }

    private static int buriedness(Human human) {
        return human.isBuriednessDefined() ? human.getBuriedness() : 0;
    }
}
