package net.monacraft.spellforge.paper;

import org.bukkit.Bukkit;

final class TickBudgetManager {
    private final EquipmentActivationBudget equipment;
    boolean equipment(org.bukkit.entity.Player player,int cost){return equipment.consume(player.getUniqueId(),Bukkit.getCurrentTick(),cost,player.isOp());}
    String equipmentRejection(org.bukkit.entity.Player player,int cost){return equipment.rejection(player.getUniqueId(),Bukkit.getCurrentTick(),cost);}
    private final double minimumTps;
    private final int maxRuntimeCost;
    TickBudgetManager(double minimumTps,int maxRuntimeCost,int playerEquipmentBudget,int serverEquipmentBudget){this.minimumTps=minimumTps;this.maxRuntimeCost=maxRuntimeCost;equipment=new EquipmentActivationBudget(Math.clamp(playerEquipmentBudget,1,1000000),Math.clamp(serverEquipmentBudget,1,10000000));}
    boolean canStart(int runtimeCost) {
        double[] tps = Bukkit.getTPS();
        return runtimeCost <= maxRuntimeCost && (tps.length == 0 || tps[0] >= minimumTps);
    }
}
