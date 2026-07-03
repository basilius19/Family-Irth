package app.familygem.constant;

public enum Relation {
    PARENT, SIBLING, HALF_SIBLING, PARTNER, CHILD,
    PATERNAL_HALF_SIBLING, MATERNAL_HALF_SIBLING;

    public static Relation get(int num) {
        switch (num) {
            case 0:
                return PARENT;
            case 1:
                return SIBLING;
            case 2:
                return PARTNER;
            case 3:
                return CHILD;
            case 4:
                return HALF_SIBLING;
            case 5:
                return PATERNAL_HALF_SIBLING;
            case 6:
                return MATERNAL_HALF_SIBLING;
        }
        return null;
    }
}
