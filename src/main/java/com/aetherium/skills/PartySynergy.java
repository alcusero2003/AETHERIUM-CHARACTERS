package com.aetherium.skills;

import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Team;
import java.util.*;

/**
 * Bounded combat synergy for explicitly registered scoreboard parties.
 * Never treats nearby strangers as allies. No background scans or persistent state.
 */
public final class PartySynergy implements Listener {
 private final JavaPlugin plugin;
 public PartySynergy(JavaPlugin plugin){this.plugin=plugin;}
 private Team party(Player p){
  Team team=p.getScoreboard().getEntryTeam(p.getName());
  if(team==null)return null;
  // Both participants must resolve to the same named party on their own scoreboard.
  return team;
 }
 private boolean allied(Player a,Player b){
  Team team=party(a),other=party(b);
  return team!=null && other!=null && team.getName().equals(other.getName())
   && team.hasEntry(b.getName()) && other.hasEntry(a.getName())
   && a.getWorld().equals(b.getWorld());
 }
 @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
 public void friendlyFire(EntityDamageByEntityEvent event){
  if(!plugin.getConfig().getBoolean("rpg-party.enabled",false))return;
  Player attacker=event.getDamager() instanceof Player p?p:
   event.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Player p?p:null;
  if(attacker==null || !(event.getEntity() instanceof Player victim))return;
  if(allied(attacker,victim) && plugin.getConfig().getBoolean("rpg-party.prevent-friendly-fire",true))
   event.setCancelled(true);
 }
 @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
 public void hit(EntityDamageByEntityEvent event){
  if(!plugin.getConfig().getBoolean("rpg-party.enabled",false))return;
  Player attacker=event.getDamager() instanceof Player p?p:
   event.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Player p?p:null;
  if(attacker==null || event.getEntity() instanceof Player)return;
  if(CharacterBridge.field(attacker,"role").isBlank())return;
  int allies=0;Set<String> roles=new HashSet<>();
  int maxAllies=Math.max(1,Math.min(8,plugin.getConfig().getInt("rpg-party.max-nearby-allies",5)));
  double radius=Math.max(2,Math.min(24,plugin.getConfig().getDouble("rpg-party.radius",8)));
  for(Entity entity:attacker.getNearbyEntities(radius,Math.min(radius,8),radius)){
   if(!(entity instanceof Player other)||other.equals(attacker)||other.isDead()||!other.isOnline())continue;
   if(!allied(attacker,other))continue;
   String role=CharacterBridge.field(other,"role").toLowerCase(Locale.ROOT);
   if(!role.isBlank()){roles.add(role);allies++;if(allies>=maxAllies)break;}
  }
  if(allies==0)return;
  double perRole=Math.max(0,Math.min(.05,plugin.getConfig().getDouble("rpg-party.bonus-per-unique-role",.02)));
  double cap=Math.max(0,Math.min(.25,plugin.getConfig().getDouble("rpg-party.maximum-bonus",.08)));
  event.setDamage(event.getDamage()*(1+Math.min(cap,roles.size()*perRole)));
 }
}
