package com.aetherium.skills;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import java.util.*;

/** Lightweight RPG passive combat modifiers, only on real attack events. */
public final class CombatStatsListener implements Listener {
 private final JavaPlugin plugin;
 private final Map<UUID,Long> controlCooldown=new HashMap<>();
 public CombatStatsListener(JavaPlugin plugin){this.plugin=plugin;}
 private int stat(Player p,String name){return CharacterBridge.stat(p,name);}
 private boolean pvpAllowed(Player a,LivingEntity target){
  return !(target instanceof Player)|| (a.getWorld().getPVP()&&plugin.getConfig().getBoolean("rpg-stats.allow-pvp",false));
 }
 @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
 public void attack(EntityDamageByEntityEvent event){
  if(!plugin.getConfig().getBoolean("rpg-stats.enabled",true))return;
  if(!(event.getEntity() instanceof LivingEntity target))return;
  Player attacker=event.getDamager() instanceof Player p?p:
   event.getDamager() instanceof Projectile projectile&&projectile.getShooter() instanceof Player p?p:null;
  if(attacker==null||!pvpAllowed(attacker,target)||CharacterBridge.field(attacker,"class").isBlank())return;
  boolean projectile=event.getDamager() instanceof Projectile;
  double precision=Math.min(.12,stat(attacker,"precision")*.001);
  double crit=Math.min(.18,stat(attacker,"crit")*.0015);
  double luck=Math.min(.04,stat(attacker,"luck")*.0004);
  double agility=Math.min(.12,stat(attacker,"agility")*.001);
  double haste=Math.min(.10,stat(attacker,"haste")*.001);
  String clazz=CharacterBridge.field(attacker,"class");
  String role=CharacterBridge.field(attacker,"role");
  double passive= switch(clazz){
   case "espadachin","samurai","ronin","duelista","guerrero" -> projectile?0:.06;
   case "arquero","ballestero","tirador","cazador","rastreador" -> projectile?.08:0;
   case "asesino","ninja" -> .04;
   case "berserker","gladiador","pugilista" -> attacker.getHealth()<attacker.getMaxHealth()*.5?.10:.02;
   case "paladin","caballero","guardian","centinela" -> .02;
   default -> 0;
  };
  if(role.equals("dano"))passive+=.01;
  double chance=Math.min(.30,crit+luck+(clazz.equals("asesino")||clazz.equals("ninja")?.04:0));
  double damage=event.getDamage()*(1+(projectile?precision:agility)+haste+Math.min(.12,passive));
  if(Math.random()<chance){damage*=1.35;attacker.getWorld().spawnParticle(Particle.CRIT,target.getLocation().add(0,1,0),4,.2,.2,.2,0);}
  event.setDamage(Math.min(event.getDamage()*1.6,damage));
  long now=System.currentTimeMillis();
  if(stat(attacker,"control")>=10&&now-controlCooldown.getOrDefault(attacker.getUniqueId(),0L)>8000&&Math.random()<Math.min(.15,stat(attacker,"control")*.001)){
   target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,30,0));controlCooldown.put(attacker.getUniqueId(),now);
  }
 }
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
 public void defense(EntityDamageEvent event){
  if(!plugin.getConfig().getBoolean("rpg-stats.enabled",true))return;
  if(!(event.getEntity() instanceof Player p)||CharacterBridge.field(p,"class").isBlank())return;
  if(event instanceof EntityDamageByEntityEvent combat && !plugin.getConfig().getBoolean("rpg-stats.allow-pvp",false)){
   Entity damager=combat.getDamager();
   if(damager instanceof Player || damager instanceof Projectile shot && shot.getShooter() instanceof Player)return;
  }
  String clazz=CharacterBridge.field(p,"class");
  double classDefense= switch(clazz){
   case "guardian","centinela","caballero","paladin","tanque" -> .06;
   case "monje","chaman","druida" -> .03;
   default -> 0;
  };
  double reduction=Math.min(.35,stat(p,"defense")*.002+stat(p,"resilience")*.001+classDefense);
  if(event.getCause()==EntityDamageEvent.DamageCause.VOID||event.getCause()==EntityDamageEvent.DamageCause.SUICIDE)return;
  event.setDamage(Math.max(0,event.getDamage()*(1-reduction)));
 }
 @EventHandler public void quit(PlayerQuitEvent e){controlCooldown.remove(e.getPlayer().getUniqueId());}
}
