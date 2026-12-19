package com.aetherium.skills;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scoreboard.Team;
import java.util.*;

/** Explicit scoreboard-party support skill, bounded and cooldown-protected. */
public final class PartyAbilities implements CommandExecutor,Listener {
 private final JavaPlugin plugin;
 private final Map<UUID,Long> cooldown=new HashMap<>();
 private final Map<UUID,Long> techniqueCooldown=new HashMap<>();
 private final Map<UUID,ComboCast> recentCasts=new HashMap<>();
 private final Map<UUID,Long> comboCooldown=new HashMap<>();
 private record ComboCast(String family,long at) {}
 public PartyAbilities(JavaPlugin plugin){this.plugin=plugin;}
 @EventHandler public void quit(PlayerQuitEvent event){cooldown.remove(event.getPlayer().getUniqueId());techniqueCooldown.remove(event.getPlayer().getUniqueId());recentCasts.remove(event.getPlayer().getUniqueId());comboCooldown.remove(event.getPlayer().getUniqueId());}
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
  if(!(sender instanceof Player player)){sender.sendMessage("Solo jugadores.");return true;}
  if(args.length>0&&args[0].equalsIgnoreCase("technique"))return technique(player);
  if(args.length==0||!args[0].equalsIgnoreCase("aura")){
   player.sendMessage("§a/partyability aura §7| /partyability technique");return true;
  }
  if(!plugin.getConfig().getBoolean("rpg-party.enabled",false)||!plugin.getConfig().getBoolean("rpg-party.abilities.enabled",false)){
   player.sendMessage("§cLas habilidades de party estan desactivadas.");return true;
  }
  Team team=player.getScoreboard().getEntryTeam(player.getName());
  if(team==null){player.sendMessage("§cDebes pertenecer a una party reconocida.");return true;}
  long now=System.currentTimeMillis();
  if(cooldown.getOrDefault(player.getUniqueId(),0L)>now){
   player.sendMessage("§7Espera "+((cooldown.get(player.getUniqueId())-now+999)/1000)+"s.");return true;
  }
  double radius=Math.max(2,Math.min(16,plugin.getConfig().getDouble("rpg-party.abilities.radius",8)));
  List<Player> allies=new ArrayList<>();
  for(Player other:player.getWorld().getPlayers()){
   if(other.equals(player)||other.isDead()||other.getLocation().distanceSquared(player.getLocation())>radius*radius)continue;
   Team their=other.getScoreboard().getEntryTeam(other.getName());
   if(their!=null&&team.getName().equals(their.getName())&&team.hasEntry(other.getName())&&their.hasEntry(player.getName())){
    allies.add(other);
    if(allies.size()>=8)break;
   }
  }
  if(allies.isEmpty()){player.sendMessage("§cNecesitas al menos un aliado de tu party cerca.");return true;}
  String evolution=CharacterBridge.field(player,"evolution").toLowerCase(Locale.ROOT);
  org.bukkit.configuration.ConfigurationSection aura=plugin.getConfig().getConfigurationSection("rpg-party.evolution-auras."+evolution);
  if(aura==null)aura=plugin.getConfig().getDefaults()==null?null:plugin.getConfig().getDefaults().getConfigurationSection("rpg-party.evolution-auras."+evolution);
  String role=CharacterBridge.field(player,"role").toLowerCase(Locale.ROOT);
  PotionEffectType effect;
  String auraName;
  if(aura!=null){
   auraName=aura.getString("name","Aura de "+evolution.replace('_',' '));
   effect=switch(aura.getString("effect","speed").toLowerCase(Locale.ROOT)){
    case "resistance" -> PotionEffectType.RESISTANCE;
    case "regeneration" -> PotionEffectType.REGENERATION;
    case "strength" -> PotionEffectType.STRENGTH;
    case "haste" -> PotionEffectType.HASTE;
    case "fire_resistance" -> PotionEffectType.FIRE_RESISTANCE;
    case "jump_boost" -> PotionEffectType.JUMP_BOOST;
    case "absorption" -> PotionEffectType.ABSORPTION;
    default -> PotionEffectType.SPEED;
   };
  }else{
   auraName="Aura Cooperativa";
   effect=switch(role){
    case "tanque","guardian","defensa" -> PotionEffectType.RESISTANCE;
    case "sanador","soporte","healer" -> PotionEffectType.REGENERATION;
    case "arquero","asesino","explorador" -> PotionEffectType.SPEED;
    default -> PotionEffectType.STRENGTH;
   };
  }
  // Distinct secondary effects are configurable per evolution; bounded to two effects total.
  PotionEffectType secondary=null;
  if(aura!=null){
   secondary=switch(aura.getString("secondary","none").toLowerCase(Locale.ROOT)){
    case "speed" -> PotionEffectType.SPEED;
    case "haste" -> PotionEffectType.HASTE;
    case "resistance" -> PotionEffectType.RESISTANCE;
    case "regeneration" -> PotionEffectType.REGENERATION;
    case "fire_resistance" -> PotionEffectType.FIRE_RESISTANCE;
    case "jump_boost" -> PotionEffectType.JUMP_BOOST;
    case "absorption" -> PotionEffectType.ABSORPTION;
    case "strength" -> PotionEffectType.STRENGTH;
    default -> null;
   };
  }
  int seconds=Math.max(2,Math.min(15,aura==null?
   plugin.getConfig().getInt("rpg-party.abilities.duration-seconds",6):
   aura.getInt("duration-seconds",plugin.getConfig().getInt("rpg-party.abilities.duration-seconds",6))));
  PotionEffect buff=new PotionEffect(effect,seconds*20,0,false,true,true);
  player.addPotionEffect(buff);
  for(Player ally:allies)ally.addPotionEffect(buff);
  if(secondary!=null&&secondary!=effect){
   PotionEffect extra=new PotionEffect(secondary,Math.max(20,seconds*10),0,false,true,true);
   player.addPotionEffect(extra);
   for(Player ally:allies)ally.addPotionEffect(extra);
  }
  // Tactical pulse: one bounded, immediate mechanic per evolution.
  if(aura!=null){
   String tactical=aura.getString("tactical","none").toLowerCase(Locale.ROOT);
   List<Player> recipients=new ArrayList<>(allies);
   recipients.add(player);
   for(Player target:recipients){
    switch(tactical){
     case "heal" -> {
      double max=target.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)==null?20:
       target.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
      target.setHealth(Math.min(max,target.getHealth()+Math.max(1,Math.min(4,aura.getDouble("tactical-power",2)))));
     }
     case "cleanse" -> {
      for(PotionEffect current:new ArrayList<>(target.getActivePotionEffects())){
       if(current.getType().equals(PotionEffectType.POISON)||
          current.getType().equals(PotionEffectType.WITHER)||
          current.getType().equals(PotionEffectType.SLOWNESS)||
          current.getType().equals(PotionEffectType.WEAKNESS)){
        target.removePotionEffect(current.getType());
       }
      }
     }
     case "feed" -> target.setFoodLevel(Math.min(20,target.getFoodLevel()+2));
     case "saturation" -> target.setSaturation(Math.min(target.getFoodLevel(),target.getSaturation()+2f));
     case "extinguish" -> target.setFireTicks(0);
     case "shield" -> target.setAbsorptionAmount(Math.min(8,target.getAbsorptionAmount()+2));
     case "air" -> target.setRemainingAir(Math.min(target.getMaximumAir(),target.getRemainingAir()+60));
     case "cool" -> target.setFreezeTicks(0);
     default -> {}
    }
   }
  }
  int wait=Math.max(10,Math.min(300,aura==null?
   plugin.getConfig().getInt("rpg-party.abilities.cooldown-seconds",45):
   aura.getInt("cooldown-seconds",plugin.getConfig().getInt("rpg-party.abilities.cooldown-seconds",45))));
  cooldown.put(player.getUniqueId(),now+wait*1000L);
  Particle visual=Particle.HAPPY_VILLAGER;
  if(aura!=null){
   visual=switch(aura.getString("visual","nature").toLowerCase(Locale.ROOT)){
    case "arcane" -> Particle.ENCHANT;
    case "flame" -> Particle.FLAME;
    case "shadow" -> Particle.WITCH;
    case "ice" -> Particle.SNOWFLAKE;
    case "celestial" -> Particle.END_ROD;
    case "storm" -> Particle.ELECTRIC_SPARK;
    case "soul" -> Particle.SOUL_FIRE_FLAME;
    default -> Particle.HAPPY_VILLAGER;
   };
  }
  player.getWorld().spawnParticle(visual,player.getLocation().add(0,1,0),Math.min(24,4+allies.size()*3),.7,.5,.7,0);
  player.getWorld().playSound(player.getLocation(),Sound.BLOCK_BEACON_ACTIVATE,.5f,1.3f);
  player.sendMessage("§a✦ "+auraName+" activada para "+allies.size()+" aliados.");
  return true;
 }
 /** Instant, bounded combat technique. No scheduled tasks, world edits or entity spawns. */
 private boolean technique(Player player){
  if(!plugin.getConfig().getBoolean("rpg-party.enabled",false)||
     !plugin.getConfig().getBoolean("rpg-party.abilities.enabled",false)||
     !plugin.getConfig().getBoolean("rpg-party.techniques.enabled",false)){
   player.sendMessage("§cTecnicas cooperativas desactivadas.");return true;
  }
  String evolution=CharacterBridge.field(player,"evolution").toLowerCase(Locale.ROOT);
  org.bukkit.configuration.ConfigurationSection spec=plugin.getConfig().getConfigurationSection("rpg-party.evolution-auras."+evolution);
  if(spec==null&&plugin.getConfig().getDefaults()!=null)
   spec=plugin.getConfig().getDefaults().getConfigurationSection("rpg-party.evolution-auras."+evolution);
  if(spec==null){player.sendMessage("§cTu evolucion no tiene tecnica registrada.");return true;}
  Team team=player.getScoreboard().getEntryTeam(player.getName());
  if(team==null){player.sendMessage("§cNecesitas una party reconocida.");return true;}
  long now=System.currentTimeMillis();
  if(techniqueCooldown.getOrDefault(player.getUniqueId(),0L)>now){
   player.sendMessage("§7Tecnica en recarga.");return true;
  }
  double radius=Math.max(2,Math.min(10,plugin.getConfig().getDouble("rpg-party.techniques.radius",6)));
  int maxTargets=Math.max(1,Math.min(6,plugin.getConfig().getInt("rpg-party.techniques.max-targets",4)));
  String kind=spec.getString("technique","arcane_burst").toLowerCase(Locale.ROOT);
  // Directional targeting, deterministic nearest-first and safe defaults for NPCs/pets.
  org.bukkit.util.Vector forward=player.getEyeLocation().getDirection().normalize();
  List<org.bukkit.entity.LivingEntity> candidates=new ArrayList<>();
  for(org.bukkit.entity.Entity entity:player.getNearbyEntities(radius,radius,radius)){
   if(!(entity instanceof org.bukkit.entity.LivingEntity target)||target.equals(player)||target.isDead())continue;
   if(target instanceof org.bukkit.entity.ArmorStand || target instanceof org.bukkit.entity.Villager ||
      target instanceof org.bukkit.entity.WanderingTrader || target instanceof org.bukkit.entity.Tameable ||
      target instanceof org.bukkit.entity.AbstractHorse)continue;
   if(!plugin.getConfig().getBoolean("rpg-party.techniques.allow-neutral-targets",false)
      && !(target instanceof org.bukkit.entity.Monster) && !(target instanceof Player))continue;
   org.bukkit.util.Vector offset=target.getLocation().add(0,target.getHeight()*0.5,0).toVector()
     .subtract(player.getEyeLocation().toVector());
   if(offset.lengthSquared()<0.01 || offset.normalize().dot(forward)<0.35)continue;
   candidates.add(target);
  }
  candidates.sort(Comparator.comparingDouble(target->target.getLocation().distanceSquared(player.getLocation())));
  int hit=0;
  for(org.bukkit.entity.LivingEntity target:candidates){
   if(hit>=maxTargets)break;
   if(target instanceof Player other){
    if(!plugin.getConfig().getBoolean("rpg-party.techniques.allow-pvp",false))continue;
    Team theirs=other.getScoreboard().getEntryTeam(other.getName());
    if(theirs!=null&&team.getName().equals(theirs.getName())&&team.hasEntry(other.getName()))continue;
   }
   if(!player.hasLineOfSight(target))continue;
   switch(kind){
    case "frost_bind" -> target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,60,0));
    case "shadow_mark" -> target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,80,0));
    case "soul_drain" -> {
     target.damage(2,player);
     double max=player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)==null?20:
      player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
     player.setHealth(Math.min(max,player.getHealth()+1));
    }
    case "thunder_strike" -> target.damage(3,player);
    case "fire_brand" -> {target.setFireTicks(Math.max(target.getFireTicks(),40));target.damage(1,player);}
    case "guard_break" -> target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS,60,0));
    case "nature_bind" -> target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,80,1));
    case "celestial_judgment" -> target.damage(2.5,player);
    default -> target.damage(2,player);
   }
   hit++;
  }
  if(hit==0){player.sendMessage("§7No hay objetivos validos a tu alcance.");return true;}
  // A successful cast may resonate with one nearby party member's recent DIFFERENT family.
  // Only active party members are inspected; no repeating tasks or global entity scans.
  String family=spec.getString("combo-family",kind).toLowerCase(Locale.ROOT);
  long window=Math.max(1000,Math.min(10000,plugin.getConfig().getLong("rpg-party.techniques.combo-window-ms",5000)));
  boolean combo=false;
  String partnerFamily="";
  long comboWait=Math.max(1000,Math.min(30000,plugin.getConfig().getLong("rpg-party.techniques.combo-cooldown-ms",8000)));
  UUID partnerId=null;
  for(Player ally:player.getWorld().getPlayers()){
   if(comboCooldown.getOrDefault(player.getUniqueId(),0L)>now)break;
   if(ally.equals(player)||ally.isDead()||ally.getLocation().distanceSquared(player.getLocation())>radius*radius)continue;
   if(comboCooldown.getOrDefault(ally.getUniqueId(),0L)>now)continue;
   Team allyTeam=ally.getScoreboard().getEntryTeam(ally.getName());
   if(allyTeam==null||!team.getName().equals(allyTeam.getName())||
      !team.hasEntry(ally.getName())||!allyTeam.hasEntry(player.getName()))continue;
   ComboCast last=recentCasts.get(ally.getUniqueId());
   if(last!=null&&now>=last.at()&&now-last.at()<=window&&!last.family().equals(family)){
    combo=true;partnerFamily=last.family();partnerId=ally.getUniqueId();break;
   }
  }
  recentCasts.put(player.getUniqueId(),new ComboCast(family,now));
  if(combo){
   if(partnerId!=null){recentCasts.remove(partnerId);comboCooldown.put(partnerId,now+comboWait);}
   comboCooldown.put(player.getUniqueId(),now+comboWait);
   // Pair-specific resonance: distinct defensive/support mechanics without spawning entities.
   int seconds=Math.max(2,Math.min(6,plugin.getConfig().getInt("rpg-party.techniques.combo-buff-seconds",4)));
   String pair=family.compareTo(partnerFamily)<0?family+"+"+partnerFamily:partnerFamily+"+"+family;
   String comboType;
   if(pair.contains("fire")&&pair.contains("frost"))comboType="thermal";
   else if(pair.contains("celestial")&&pair.contains("shadow"))comboType="twilight";
   else if(pair.contains("nature")&&pair.contains("soul"))comboType="renewal";
   else if(pair.contains("storm")&&pair.contains("arcane"))comboType="conduction";
   else if(pair.contains("martial")&&pair.contains("celestial"))comboType="bulwark";
   else if(pair.contains("fire")&&pair.contains("storm"))comboType="plasma";
   else if(pair.contains("frost")&&pair.contains("shadow"))comboType="black_ice";
   else if(pair.contains("arcane")&&pair.contains("soul"))comboType="soul_rift";
   else if(pair.contains("nature")&&pair.contains("storm"))comboType="thorn_storm";
   else comboType="resonance";
   List<Player> beneficiaries=new ArrayList<>();
   beneficiaries.add(player);
   for(Player ally:player.getWorld().getPlayers()){
    if(beneficiaries.size()>=5)break;
    if(ally.equals(player)||ally.isDead()||ally.getLocation().distanceSquared(player.getLocation())>radius*radius)continue;
    Team allyTeam=ally.getScoreboard().getEntryTeam(ally.getName());
    if(allyTeam!=null&&team.getName().equals(allyTeam.getName())&&
       team.hasEntry(ally.getName())&&allyTeam.hasEntry(player.getName()))beneficiaries.add(ally);
   }
   boolean offensive=comboType.equals("plasma")||comboType.equals("black_ice")||
      comboType.equals("soul_rift")||comboType.equals("thorn_storm");
   boolean offensiveEnabled=plugin.getConfig().getBoolean("rpg-party.techniques.offensive-combos-enabled",false);
   for(Player ally:beneficiaries){
    if(offensive&&!offensiveEnabled)continue;
    switch(comboType){
     case "thermal" -> {
      ally.setFireTicks(0);
      ally.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE,seconds*20,0,false,true,true));
     }
     case "twilight" -> {
      ally.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,seconds*20,0,false,true,true));
     }
     case "renewal" -> {
      double max=ally.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)==null?20:
       ally.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
      ally.setHealth(Math.min(max,ally.getHealth()+2));
     }
     case "conduction" -> ally.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,seconds*20,0,false,true,true));
     case "bulwark" -> ally.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,seconds*20,0,false,true,true));
     default -> ally.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION,seconds*20,0,false,true,true));
    }
   }
   // Offensive resonances reuse validated candidates, but only strike hostile monsters.
   if(offensiveEnabled&&offensive){
    int struck=0;
    double damage=Math.max(0.5,Math.min(3.0,plugin.getConfig().getDouble("rpg-party.techniques.combo-damage",1.5)));
    for(org.bukkit.entity.LivingEntity enemy:candidates){
     if(struck>=Math.min(3,maxTargets))break;
     if(!(enemy instanceof org.bukkit.entity.Monster)||enemy.isDead()||!player.hasLineOfSight(enemy))continue;
     switch(comboType){
      case "plasma" -> {enemy.damage(damage,player);enemy.setFireTicks(Math.max(enemy.getFireTicks(),30));}
      case "black_ice" -> enemy.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,50,1));
      case "soul_rift" -> {enemy.damage(damage,player);enemy.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS,50,0));}
      case "thorn_storm" -> {enemy.damage(damage,player);enemy.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,30,0));}
      default -> {}
     }
     struck++;
    }
   }
   Particle comboParticle=switch(comboType){
    case "thermal" -> Particle.FLAME;
    case "twilight" -> Particle.WITCH;
    case "renewal" -> Particle.HAPPY_VILLAGER;
    case "conduction" -> Particle.ELECTRIC_SPARK;
    case "bulwark" -> Particle.END_ROD;
    case "plasma" -> Particle.ELECTRIC_SPARK;
    case "black_ice" -> Particle.SNOWFLAKE;
    case "soul_rift" -> Particle.SOUL_FIRE_FLAME;
    case "thorn_storm" -> Particle.CRIT;
    default -> Particle.ENCHANT;
   };
   if(!offensive||offensiveEnabled)
    player.getWorld().spawnParticle(comboParticle,player.getLocation().add(0,1,0),12,.5,.5,.5,0.03);
   player.sendMessage(offensive&&!offensiveEnabled?
      "§7Resonancia ofensiva desactivada: "+pair:
      "§b✦ Resonancia "+comboType+" §7("+pair+")");
  }

  int wait=Math.max(15,Math.min(120,spec.getInt("technique-cooldown-seconds",45)));
  techniqueCooldown.put(player.getUniqueId(),now+wait*1000L);
  Particle visual=switch(kind){
   case "frost_bind" -> Particle.SNOWFLAKE;
   case "shadow_mark" -> Particle.WITCH;
   case "soul_drain" -> Particle.SOUL;
   case "thunder_strike" -> Particle.ELECTRIC_SPARK;
   case "fire_brand" -> Particle.FLAME;
   case "guard_break" -> Particle.CRIT;
   case "nature_bind" -> Particle.HAPPY_VILLAGER;
   case "celestial_judgment" -> Particle.END_ROD;
   default -> Particle.ENCHANT;
  };
  // Four capped points form a visible forward trajectory, without spawning entities.
  org.bukkit.Location eye=player.getEyeLocation();
  for(int step=1;step<=4;step++){
   org.bukkit.Location point=eye.clone().add(forward.clone().multiply(step*radius/4.0));
   player.getWorld().spawnParticle(visual,point,Math.min(5,hit+1),.18,.18,.18,0.01);
  }
  player.getWorld().playSound(player.getLocation(),Sound.ENTITY_PLAYER_ATTACK_SWEEP,0.6f,1.2f);
  player.sendMessage("§d✦ "+spec.getString("technique-name","Tecnica de "+evolution.replace('_',' '))+" §7("+hit+" objetivos)");
  return true;
 }

}
