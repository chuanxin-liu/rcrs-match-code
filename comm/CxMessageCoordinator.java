package meteor.comm;

import adf.core.agent.communication.MessageManager;
import adf.core.agent.communication.standard.bundle.StandardMessage;
import adf.core.agent.communication.standard.bundle.centralized.CommandAmbulance;
import adf.core.agent.communication.standard.bundle.centralized.CommandFire;
import adf.core.agent.communication.standard.bundle.centralized.CommandPolice;
import adf.core.agent.communication.standard.bundle.information.MessageBuilding;
import adf.core.agent.communication.standard.bundle.information.MessageCivilian;
import adf.core.agent.communication.standard.bundle.information.MessageRoad;
import adf.core.agent.info.AgentInfo;
import adf.core.agent.info.ScenarioInfo;
import adf.core.agent.info.WorldInfo;
import adf.core.component.communication.CommunicationMessage;
import adf.impl.module.comm.DefaultMessageCoordinator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import rescuecore2.standard.entities.StandardEntityURN;

/**
 * Meteor radio coordinator with exact byte budgeting and physical-channel
 * de-duplication.
 *
 * <p>The stock coordinator counts bits as bytes and can append the same packet
 * three times when all roles share one physical channel. This implementation
 * gives every platoon agent a conservative share of channel capacity, sends
 * civilian state to all roles, and drops low-value road chatter first.</p>
 */
public final class CxMessageCoordinator extends DefaultMessageCoordinator {

  private static final double USABLE_BANDWIDTH = 0.85;
  private static final int MESSAGE_TYPE_BITS = 5;

  @Override
  public void coordinate(
      AgentInfo agentInfo, WorldInfo worldInfo,
      ScenarioInfo scenarioInfo, MessageManager messageManager,
      ArrayList<CommunicationMessage> sendMessageList,
      List<List<CommunicationMessage>> channelSendMessageList) {
    Map<String, StandardMessage> radio = new LinkedHashMap<>();
    Set<String> voiceFingerprints = new HashSet<>();

    for (CommunicationMessage message : sendMessageList) {
      if (!(message instanceof StandardMessage standard)) {
        continue;
      }
      String fingerprint = fingerprint(standard);
      if (!standard.isRadio()) {
        if (voiceFingerprints.add(fingerprint)) {
          channelSendMessageList.get(0).add(standard);
        }
      } else {
        radio.put(fingerprint, standard);
      }
    }
    if (scenarioInfo.getCommsChannelsCount() <= 1) {
      return;
    }

    List<StandardMessage> ordered = new ArrayList<>(radio.values());
    ordered.sort(Comparator
        .comparingInt((StandardMessage message) ->
            message.getSendingPriority().ordinal()).reversed()
        .thenComparingInt(CxMessageCoordinator::importance)
        .thenComparing(CxMessageCoordinator::fingerprint));

    int platoons = Math.max(1,
        scenarioInfo.getScenarioAgentsAt()
            + scenarioInfo.getScenarioAgentsFb()
            + scenarioInfo.getScenarioAgentsPf());
    int[] used = new int[scenarioInfo.getCommsChannelsCount()];
    for (StandardMessage message : ordered) {
      int bytes = wireBytes(message);
      for (int channel : targetChannels(
          message, agentInfo, worldInfo, scenarioInfo)) {
        if (channel <= 0
            || channel >= scenarioInfo.getCommsChannelsCount()) {
          continue;
        }
        int quota = Math.max(8, (int) Math.floor(
            scenarioInfo.getCommsChannelBandwidth(channel)
                * USABLE_BANDWIDTH / platoons));
        if (used[channel] + bytes <= quota) {
          channelSendMessageList.get(channel).add(message);
          used[channel] += bytes;
        }
      }
    }
  }

  public static int wireBytes(StandardMessage message) {
    return (MESSAGE_TYPE_BITS + message.getByteArraySize() + 7) / 8;
  }

  private Set<Integer> targetChannels(
      StandardMessage message, AgentInfo agentInfo,
      WorldInfo worldInfo, ScenarioInfo scenarioInfo) {
    Set<StandardEntityURN> receivers = new HashSet<>();
    if (message instanceof CommandAmbulance) {
      receivers.add(StandardEntityURN.AMBULANCE_TEAM);
    } else if (message instanceof CommandFire) {
      receivers.add(StandardEntityURN.FIRE_BRIGADE);
    } else if (message instanceof CommandPolice) {
      receivers.add(StandardEntityURN.POLICE_FORCE);
    } else {
      // Meteor is deliberately cross-role: civilian, building, road and agent
      // state can all affect excavation, pickup, firefighting and clearing.
      receivers.add(StandardEntityURN.AMBULANCE_TEAM);
      receivers.add(StandardEntityURN.FIRE_BRIGADE);
      receivers.add(StandardEntityURN.POLICE_FORCE);
    }

    Set<Integer> channels = new HashSet<>();
    for (StandardEntityURN receiver : receivers) {
      int[] roleChannels = getChannelsByAgentType(
          receiver, agentInfo, worldInfo, scenarioInfo, 0);
      Arrays.stream(roleChannels).filter(channel -> channel > 0)
          .forEach(channels::add);
    }
    return channels;
  }

  private static int importance(StandardMessage message) {
    if (message instanceof MessageCivilian
        || message instanceof CommandAmbulance
        || message instanceof CommandFire
        || message instanceof CommandPolice) {
      return 0;
    }
    if (message instanceof MessageBuilding) {
      return 1;
    }
    if (message instanceof MessageRoad) {
      return 3;
    }
    return 2;
  }

  private static String fingerprint(StandardMessage message) {
    return message.getClass().getName() + ':'
        + Arrays.hashCode(message.toByteArray());
  }
}
