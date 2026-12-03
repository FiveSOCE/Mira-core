package com.valkyria.core;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.lang.reflect.Method;

/** Explicit seasonal fields only. Offline inventory/XP clearing is enforced on join,
 * before ordinary gameplay. Permanent profiles, statistics and entitlements are not edited.
 */
public final class SeasonalPlayerReset implements Listener {
 private final JavaPlugin plugin;
 private final File file;
 private final YamlConfiguration state=new YamlConfiguration();
 private boolean failed;
 private static final Set<String> TARGETS=Set.of("ECONOMY","INVENTORIES","EXPERIENCE","SEASONAL_STATISTICS");
 public SeasonalPlayerReset(JavaPlugin plugin){
  this.plugin=plugin;file=new File(plugin.getDataFolder(),"seasonal-player-reset.yml");
  try{if(file.exists())state.load(file);}catch(Exception e){failed=true;plugin.getLogger().severe("Season reset journal unreadable: "+e);}
 }
 private void persist()throws IOException{
  Path p=file.toPath().toAbsolutePath();Files.createDirectories(p.getParent());Path t=Files.createTempFile(p.getParent(),".season-player-",".tmp");
  try{try(FileOutputStream out=new FileOutputStream(t.toFile())){out.write(state.saveToString().getBytes(java.nio.charset.StandardCharsets.UTF_8));out.getFD().sync();}Files.move(t,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
  finally{Files.deleteIfExists(t);}
 }
 private record EconomyBridge(Class<?> type,Object provider){}
 @SuppressWarnings({"rawtypes","unchecked"})
 private EconomyBridge economy()throws Exception{
  var vault=Bukkit.getPluginManager().getPlugin("Vault");
  if(vault==null||!vault.isEnabled())throw new IllegalStateException("Vault unavailable");
  Class<?> type=Class.forName("net.milkbowl.vault.economy.Economy",true,vault.getClass().getClassLoader());
  Object provider=Bukkit.getServicesManager().load((Class)type);
  if(provider==null)throw new IllegalStateException("No Vault economy provider");
  return new EconomyBridge(type,provider);
 }
 private double startingBalance(){
  double value=plugin.getConfig().getDouble("seasonal-reset.starting-balance",0);
  if(!Double.isFinite(value)||value<0)throw new IllegalStateException("Invalid starting balance");
  return value;
 }
 public void validate(String target,String season)throws Exception{
  if(failed||!Bukkit.isPrimaryThread()||!Bukkit.getOnlinePlayers().isEmpty()||!TARGETS.contains(target)||season==null||!season.matches("[A-Za-z0-9_-]{1,48}"))throw new IllegalStateException("Invalid reset request or active players");
  if(target.equals("ECONOMY")){
   EconomyBridge e=economy();startingBalance();
   // Vault cannot enumerate every provider's accounts. Require explicit confirmation of provider scope.
   if(!plugin.getConfig().getBoolean("seasonal-reset.confirm-vault-player-scope",false))throw new IllegalStateException("Confirm Vault provider uses global balances for known Bukkit players");
   for(String name:List.of("getBalance","hasAccount"))e.type().getMethod(name,OfflinePlayer.class);
   for(String name:List.of("depositPlayer","withdrawPlayer"))e.type().getMethod(name,OfflinePlayer.class,double.class);
  }
 }
 public void reset(String target,String season)throws Exception{
  validate(target,season);
  if(season.equals(state.getString("completed."+target)))return;
  if(target.equals("ECONOMY")){
   EconomyBridge e=economy();double desired=startingBalance();
   Method has=e.type().getMethod("hasAccount",OfflinePlayer.class),balance=e.type().getMethod("getBalance",OfflinePlayer.class);
   for(OfflinePlayer p:Bukkit.getOfflinePlayers()){
    if(!Boolean.TRUE.equals(has.invoke(e.provider(),p)))continue;
    double current=((Number)balance.invoke(e.provider(),p)).doubleValue();
    if(!Double.isFinite(current))throw new IllegalStateException("Invalid balance for "+p.getUniqueId());
    double delta=desired-current;
    if(Math.abs(delta)>0.000001){
     Object response=e.type().getMethod(delta>0?"depositPlayer":"withdrawPlayer",OfflinePlayer.class,double.class).invoke(e.provider(),p,Math.abs(delta));
     if(!Boolean.TRUE.equals(response.getClass().getMethod("transactionSuccess").invoke(response)))throw new IllegalStateException("Economy reset failed: "+p.getUniqueId());
    }
    if(Math.abs(((Number)balance.invoke(e.provider(),p)).doubleValue()-desired)>0.000001)throw new IllegalStateException("Balance verification failed: "+p.getUniqueId());
   }
  }else if(target.equals("INVENTORIES")||target.equals("EXPERIENCE")){
   // Persist exact UUID allowlist, including players currently offline. Preserve other NBT.
   // A player who has not joined since multiple resets still has the latest pending reset.
   for(OfflinePlayer p:Bukkit.getOfflinePlayers())state.set("pending."+p.getUniqueId()+"."+target,season);
  }else if(target.equals("SEASONAL_STATISTICS")){
   // Only Core-owned explicitly seasonal data. Never clear vanilla lifetime statistics.
   state.set("seasonal-statistics",null);
  }
  state.set("completed."+target,season);
  try{persist();}catch(IOException e){failed=true;throw e;}
 }
 @EventHandler(priority=EventPriority.LOWEST)
 public void join(PlayerJoinEvent event){
  Player p=event.getPlayer();String root="pending."+p.getUniqueId();
  if(failed){p.kickPlayer("Seasonal player data unavailable.");return;}
  boolean inventory=state.contains(root+".INVENTORIES"),xp=state.contains(root+".EXPERIENCE");
  if(!inventory&&!xp)return;
  try{
   if(inventory){p.getInventory().clear();p.getInventory().setArmorContents(new org.bukkit.inventory.ItemStack[4]);p.getInventory().setItemInOffHand(null);p.getEnderChest().clear();p.setItemOnCursor(null);}
   if(xp){p.setExp(0);p.setLevel(0);p.setTotalExperience(0);}
   p.saveData();
   state.set(root,null);persist();
  }catch(Exception e){failed=true;plugin.getLogger().severe("Seasonal player reset failed: "+e);p.kickPlayer("Seasonal player data reset failed.");}
 }
}
