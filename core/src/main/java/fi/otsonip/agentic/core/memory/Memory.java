package fi.otsonip.agentic.core.memory;

import java.util.List;
import java.util.Optional;

/**
 * What the twin remembers between sessions.
 *
 * <p>Three questions, and nothing else: write a turn, find the session before this one, list them. The
 * storage is not part of the contract — a JSON file and a table answer the same three, and moving from one
 * to the other must not change a caller.
 *
 * <p>{@link ThreadStore#Session} and {@link ThreadStore#Turn} are the records; they live there because they
 * were written there first and renaming them would touch every call site for no gain.
 */
public interface Memory {

    /** Records one turn. Blank text, a null user or a null session is ignored, not an error. */
    void append(String user, String sessionId, String role, String text);

    /** The newest session that is not {@code currentId}: where the twin left off before now. */
    Optional<ThreadStore.Session> previous(String user, String currentId);

    /** Every session, newest first. */
    List<ThreadStore.Session> all(String user);
}
