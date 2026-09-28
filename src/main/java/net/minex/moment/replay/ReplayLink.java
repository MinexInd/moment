package net.minex.moment.replay;

/**
 * Marks a connection that is fed by the replay engine instead of a socket.
 * Live-only subsystems (capture, packet stats) skip these connections.
 */
public interface ReplayLink {
}
