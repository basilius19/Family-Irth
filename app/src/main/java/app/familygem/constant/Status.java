package app.familygem.constant;

import org.folg.gedcom.model.EventFact;
import org.folg.gedcom.model.Family;

/**
 * Family situation.
 */
public enum Status {

    NONE, // Generic relationship
    MARRIED, DIVORCED, SEPARATED;

    /**
     * Finds the status of a family.
     */
    public static Status getStatus(Family family) {
        Status status = MARRIED; // Set all couples as married if not specified otherwise
        if (family != null) {
            boolean hasMarrTag = false;
            for (EventFact event : family.getEventsFacts()) {
                String tag = event.getTag();
                switch (tag) {
                    case "MARR":
                        hasMarrTag = true;
                        String type = event.getType();
                        if (type != null && !type.isEmpty() && !type.equals("marriage")
                                && !type.equals("civil") && !type.equals("religious") && !type.equals("common law"))
                            status = NONE;
                        break;
                    case "MARB":
                    case "MARC":
                    case "MARL":
                    case "MARS":
                        hasMarrTag = true;
                        status = MARRIED;
                        break;
                    case "DIV":
                        status = status == MARRIED ? DIVORCED : SEPARATED;
                        break;
                }
            }
        }
        return status;
    }
}
