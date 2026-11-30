package au.com.nakornthai.menu.infrastructure;

import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Set;
import java.util.UUID;

/** Call while holding the catalogue write lock. Foreign keys also protect direct SQL writes. */
public final class ComboMenuDependencies {
    private ComboMenuDependencies() {}

    public static void membership(EntityManager em, UUID collectionId, UUID itemId) {
        var names = em.createNativeQuery("""
            SELECT DISTINCT m.name FROM combo_meal_component c JOIN combo_meal m ON m.id=c.combo_id
            WHERE c.collection_id=:collection AND c.menu_item_id=:item ORDER BY m.name LIMIT 5
            """, String.class).setParameter("collection", collectionId).setParameter("item", itemId).getResultList();
        if (!names.isEmpty()) throw conflict("This collection membership is used by combo meals: " + names);
    }

    public static void choices(EntityManager em, UUID itemId, UUID groupId, Set<UUID> remaining) {
        var used = em.createNativeQuery("""
            SELECT DISTINCT o.option_id FROM combo_meal_component_option o
            WHERE o.menu_item_id=:item AND o.option_group_id=:group
            """, UUID.class).setParameter("item", itemId).setParameter("group", groupId).getResultList();
        if (!remaining.containsAll(used)) throw conflict("A fixed option is used by a combo meal. Edit the combo before removing this option.");
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
}
