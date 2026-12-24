package xero;

import net.citizensnpcs.api.npc.NPC;
import org.bukkit.entity.LivingEntity;
import java.util.UUID;

final class Bot {
    final NPC npc; final String army, kit; final UUID owner; final boolean guard;
    LivingEntity target; String enemy; boolean follow, frozen; int cooldown, healCooldown;
    Bot(NPC npc, String army, String kit, UUID owner, boolean guard) {
        this.npc = npc; this.army = army; this.kit = kit; this.owner = owner; this.guard = guard;
    }
    LivingEntity body() { return npc.isSpawned() && npc.getEntity() instanceof LivingEntity l ? l : null; }
}
