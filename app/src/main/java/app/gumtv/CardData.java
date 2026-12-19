package app.gumtv;

import java.util.List;

/** Everything shown on a card, plus its destination. Compare across refreshes by value. */
record CardData(String id, String url, String cover, String product, String title, String subtitle,
                String picture, String corner, boolean fresh, long position, long duration) {
    static int focusAfter(List<CardData> cards, String id, int previous) {
        for (int i = 0; i < cards.size(); i++) if (cards.get(i).id.equals(id)) return i;
        return Math.min(previous, cards.size() - 1);
    }
}
