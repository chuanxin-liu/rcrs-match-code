package meteor;

import adf.core.agent.action.Action;
import adf.core.agent.action.common.ActionMove;
import adf.core.agent.action.police.ActionClear;
import adf.core.agent.develop.DevelopData;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.agent.module.ModuleManager;
import adf.core.component.extaction.ExtAction;
import adf.core.debug.DefaultLogger;
import adf.impl.extaction.DefaultExtActionClear;
import java.util.Collection;
import org.apache.log4j.Logger;
import rescuecore2.misc.geometry.Vector2D;
import rescuecore2.standard.entities.Blockade;
import rescuecore2.standard.entities.Road;
import rescuecore2.standard.entities.StandardEntity;
import rescuecore2.worldmodel.EntityID;

/**
 * Default clear action with a small deadlock guard.
 *
 * <p>The default action occasionally keeps issuing the same move while the
 * police is already inside a blocked road. If the police stays in the same
 * area with the same target for several turns, this class forces a clear
 * command toward the nearest known blockade.</p>
 */
public class CxExtActionClear extends DefaultExtActionClear {

  private final int stuckThreshold;
  private final int clearDistance;
  private final Logger logger;

  private EntityID target;
  private EntityID previousTarget;
  private EntityID previousPosition;
  private EntityID positionTwoTurnsAgo;
  private int stagnantSteps;
  private int forcedAttempts;
  private boolean previousWasAreaClear;
  private int previousAreaClearX;
  private int previousAreaClearY;
  private int repeatedAreaClearSteps;

  public CxExtActionClear(AgentInfo ai, WorldInfo wi, ScenarioInfo si,
      ModuleManager moduleManager, DevelopData developData) {
    super(ai, wi, si, moduleManager, developData);
    this.stuckThreshold = developData.getInteger(
        "CxExtActionClear.stuckThreshold", 4);
    this.clearDistance = si.getClearRepairDistance();
    this.logger = DefaultLogger.getLogger(ai.me());
    this.target = null;
    this.previousTarget = null;
    this.previousPosition = null;
    this.positionTwoTurnsAgo = null;
    this.stagnantSteps = 0;
    this.forcedAttempts = 0;
    this.previousWasAreaClear = false;
    this.previousAreaClearX = 0;
    this.previousAreaClearY = 0;
    this.repeatedAreaClearSteps = 0;
    this.logger.info("CX_VERSION agent=" + ai.getID().getValue()
        + " version=5 stuckThreshold=" + this.stuckThreshold
        + " assignment=CROWD_AWARE_SOFT_NEAREST"
        + " areaClearSweep=true");
  }

  @Override
  public ExtAction setTarget(EntityID target) {
    if (this.target == null ? target != null : !this.target.equals(target)) {
      this.forcedAttempts = 0;
      this.repeatedAreaClearSteps = 0;
      this.previousWasAreaClear = false;
    }
    this.target = target;
    super.setTarget(target);
    return this;
  }

  @Override
  public ExtAction calc() {
    super.calc();
    Action defaultAction = this.result;

    EntityID position = this.agentInfo.getPosition();
    boolean sameTarget = this.target != null
        && this.target.equals(this.previousTarget);
    boolean samePosition = position != null
        && position.equals(this.previousPosition);
    boolean twoAreaOscillation = position != null
        && position.equals(this.positionTwoTurnsAgo);
    boolean stalled = samePosition || twoAreaOscillation;
    if (sameTarget && stalled) {
      this.stagnantSteps++;
    } else {
      this.stagnantSteps = 0;
    }

    ActionClear defaultClear = defaultAction instanceof ActionClear
        ? (ActionClear) defaultAction : null;
    boolean isAreaClear = defaultClear != null
        && !defaultClear.getUseOldFunction();
    boolean repeatedAreaClear = isAreaClear
        && this.previousWasAreaClear
        && defaultClear.getPosX() == this.previousAreaClearX
        && defaultClear.getPosY() == this.previousAreaClearY;
    if (sameTarget && stalled && repeatedAreaClear) {
      this.repeatedAreaClearSteps++;
    } else {
      this.repeatedAreaClearSteps = 0;
    }

    this.previousWasAreaClear = isAreaClear;
    if (isAreaClear) {
      this.previousAreaClearX = defaultClear.getPosX();
      this.previousAreaClearY = defaultClear.getPosY();
    }

    this.positionTwoTurnsAgo = this.previousPosition;
    this.previousPosition = position;
    this.previousTarget = this.target;

    if (this.stagnantSteps < this.stuckThreshold) {
      return this;
    }

    int nextAttempt = this.forcedAttempts + 1;
    Action forcedClear = null;
    String trigger = "NONE";
    if (defaultAction instanceof ActionMove) {
      forcedClear = getForcedClearAction(position,
          (ActionMove) defaultAction, nextAttempt);
      trigger = "MOVE_STAGNATION";
    } else if (isAreaClear
        && this.repeatedAreaClearSteps >= this.stuckThreshold) {
      forcedClear = getRepeatedAreaClearAction(position,
          defaultClear, nextAttempt);
      trigger = "AREA_CLEAR_REPEAT";
    }
    if (forcedClear != null) {
      this.result = forcedClear;
      this.forcedAttempts = nextAttempt;
      ActionClear clear = (ActionClear) forcedClear;
      String mode = clear.getUseOldFunction()
          ? "KNOWN_BLOCKADE"
          : (trigger.equals("AREA_CLEAR_REPEAT")
              ? "AREA_DIRECTION_SWEEP" : "MOVE_DIRECTION");
      this.logger.info("CX_ACTION time=" + this.agentInfo.getTime()
          + " agent=" + this.agentInfo.getID().getValue()
          + " event=STUCK_FORCE_CLEAR position=" + position.getValue()
          + " target=" + (this.target == null ? -1 : this.target.getValue())
          + " stagnantSteps=" + this.stagnantSteps
          + " repeatedAreaClearSteps=" + this.repeatedAreaClearSteps
          + " trigger=" + trigger
          + " mode=" + mode
          + " attempt=" + this.forcedAttempts);
      this.stagnantSteps = 0;
      this.repeatedAreaClearSteps = 0;
    }
    return this;
  }

  private Action getForcedClearAction(EntityID positionID,
      ActionMove defaultMove, int attempt) {
    if (positionID == null) {
      return null;
    }

    StandardEntity position = this.worldInfo.getEntity(positionID);
    Collection<Blockade> blockades = position instanceof Road
        ? this.worldInfo.getBlockades((Road) position)
        : java.util.Collections.emptyList();
    Blockade nearest = null;
    int nearestDistance = Integer.MAX_VALUE;
    for (Blockade blockade : blockades) {
      if (blockade == null) {
        continue;
      }
      int distance = this.worldInfo.getDistance(this.agentInfo.me(), blockade);
      if (distance >= 0 && distance < nearestDistance) {
        nearest = blockade;
        nearestDistance = distance;
      }
    }

    if (nearest == null) {
      return getDirectionalClear(defaultMove, attempt);
    }
    if (nearestDistance <= this.clearDistance) {
      return new ActionClear(nearest);
    }
    if (!nearest.isXDefined() || !nearest.isYDefined()) {
      return getDirectionalClear(defaultMove, attempt);
    }

    Vector2D direction = new Vector2D(
        nearest.getX() - this.agentInfo.getX(),
        nearest.getY() - this.agentInfo.getY());
    if (direction.getLength() == 0) {
      return new ActionClear(nearest);
    }
    return new ActionClear(this.agentInfo,
        direction.normalised().scale(this.clearDistance));
  }

  /**
   * The default action can repeatedly emit the same AK_CLEAR_AREA coordinate
   * even though no blockade is removed. Prefer a directly reachable known
   * blockade; otherwise sweep around the ineffective vector.
   */
  private Action getRepeatedAreaClearAction(EntityID positionID,
      ActionClear defaultClear, int attempt) {
    if (positionID == null || defaultClear == null) {
      return null;
    }

    StandardEntity position = this.worldInfo.getEntity(positionID);
    Collection<Blockade> blockades = position instanceof Road
        ? this.worldInfo.getBlockades((Road) position)
        : java.util.Collections.emptyList();
    Blockade nearest = null;
    int nearestDistance = Integer.MAX_VALUE;
    for (Blockade blockade : blockades) {
      if (blockade == null) {
        continue;
      }
      int distance = this.worldInfo.getDistance(this.agentInfo.me(), blockade);
      if (distance >= 0 && distance < nearestDistance) {
        nearest = blockade;
        nearestDistance = distance;
      }
    }
    if (nearest != null && nearestDistance <= this.clearDistance) {
      return new ActionClear(nearest);
    }

    Vector2D direction = new Vector2D(
        defaultClear.getPosX() - this.agentInfo.getX(),
        defaultClear.getPosY() - this.agentInfo.getY());
    if (direction.getLength() == 0 && nearest != null
        && nearest.isXDefined() && nearest.isYDefined()) {
      direction = new Vector2D(
          nearest.getX() - this.agentInfo.getX(),
          nearest.getY() - this.agentInfo.getY());
    }
    if (direction.getLength() == 0) {
      return null;
    }

    // Zero degrees is the direction that already failed repeatedly.
    double[] angles = {30.0, -30.0, 60.0, -60.0, 90.0, -90.0, 180.0};
    double angle = Math.toRadians(angles[(attempt - 1) % angles.length]);
    double cos = Math.cos(angle);
    double sin = Math.sin(angle);
    direction = new Vector2D(
        direction.getX() * cos - direction.getY() * sin,
        direction.getX() * sin + direction.getY() * cos);
    return new ActionClear(this.agentInfo,
        direction.normalised().scale(this.clearDistance));
  }

  /**
   * When a road references an unseen blockade, there is no entity ID that can
   * be cleared directly. The repeated position-based move still tells us which
   * direction is blocked, so clear along that vector instead of repeating the
   * same move forever.
   */
  private Action getDirectionalClear(ActionMove move, int attempt) {
    if (move == null || !move.getUsePosition()) {
      return null;
    }

    Vector2D direction = new Vector2D(
        move.getPosX() - this.agentInfo.getX(),
        move.getPosY() - this.agentInfo.getY());
    if (direction.getLength() == 0) {
      return null;
    }

    // Repeating exactly the same clear vector can miss a blockade polygon.
    // Sweep around the requested direction on subsequent attempts.
    double[] angles = {0.0, 30.0, -30.0, 60.0, -60.0, 90.0, -90.0};
    double angle = Math.toRadians(angles[(attempt - 1) % angles.length]);
    double cos = Math.cos(angle);
    double sin = Math.sin(angle);
    direction = new Vector2D(
        direction.getX() * cos - direction.getY() * sin,
        direction.getX() * sin + direction.getY() * cos);
    return new ActionClear(this.agentInfo,
        direction.normalised().scale(this.clearDistance));
  }
}
