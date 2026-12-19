package com.mira.tester.map;

import com.mira.tester.audit.Snapshot;

/**
 * How a run decides what to do next. A coverage strategy with a model inside it, not a conversation partner:
 * it is asked which untried action is most likely to reach somewhere new, and what it expects to happen.
 */
public interface Strategy {

    /**
     * The next action, or null when there is nothing worth doing on this screen. The strategy only ever names
     * an action from the list it was given.
     */
    AppMap.Action choose(AppMap map, AppMap.Node here, java.util.List<AppMap.Action> untried,
                         Snapshot now) throws Exception;

    /** Called after a transition was taken and recorded. */
    default void observed(AppMap map, AppMap.Edge edge) {
    }

    /** A word for the panel. */
    String phase();

    /** What the model client is waiting on, if anything. */
    default String waiting() {
        return "";
    }

    /** The run is over for this strategy: no more actions to ask for. */
    default boolean done() {
        return false;
    }

    /** Continue after a stop: clear whatever made it stop. */
    default void resume() {
    }
}
