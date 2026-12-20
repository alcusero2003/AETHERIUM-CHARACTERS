package com.aetherium.characters.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Published after a player's race or class has been changed and persisted.
 * Fired synchronously on the server thread.
 */
public final class CharacterChangedEvent extends Event {
    public enum ChangeType { RACE, CLASS }

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final ChangeType changeType;
    private final String previousId;
    private final String currentId;

    public CharacterChangedEvent(UUID playerId, ChangeType changeType, String previousId, String currentId) {
        this.playerId = playerId;
        this.changeType = changeType;
        this.previousId = previousId == null ? "" : previousId;
        this.currentId = currentId == null ? "" : currentId;
    }

    public UUID getPlayerId() { return playerId; }
    public ChangeType getChangeType() { return changeType; }
    public String getPreviousId() { return previousId; }
    public String getCurrentId() { return currentId; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
