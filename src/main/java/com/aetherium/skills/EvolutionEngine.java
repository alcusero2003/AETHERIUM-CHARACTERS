package com.aetherium.skills;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;
import java.io.File;
import java.lang.reflect.Method;
import java.util.*;

/** One unique, bounded ability per evolution; server-side damage and stat scaling. */
public final class EvolutionEngine implements CommandExecutor,TabCompleter,Listener {
 private final JavaPlugin plugin;
 private YamlConfiguration config;
 private final Map<UUID,Long> cooldown=new HashMap<>();
 private final Map<UUID,Double> energy=new HashMap<>();
 private final Map<UUID,Long> energyTick=new HashMap<>();
 public EvolutionEngine(JavaPlugin plugin){this.plugin=plugin;reload();}
 public void reload(){File f=new File(plugin.getDataFolder(),"evolutions.yml");if(!f.exists())plugin.saveResource("evolutions.yml",false);config=YamlConfiguration.loadConfiguration(f);}
 @EventHandler public void quit(PlayerQuitEvent e){cooldown.remove(e.getPlayer().getUniqueId());energy.remove(e.getPlayer().getUniqueId());energyTick.remove(e.getPlayer().getUniqueId());}
 private int stat(Player p,String name){ return CharacterBridge.stat(p,name); }

 void catalog(Player p,List<String[]> rows){
  var root=config.getConfigurationSection("skills");if(root==null)return;
  String current=CharacterBridge.field(p,"evolution");
  for(String id:root.getKeys(false)){
   var e=root.getConfigurationSection(id);if(e==null)continue;
   if(!id.equals(current)&&!CharacterBridge.chooseEvolutionPreview(p,id))continue;
   rows.add(new String[]{"evolution:"+id,e.getString("name",id),String.valueOf(id.equals(current)),
    "Evolución "+id.replace('_',' '),"Energía "+e.getInt("cost",20)+" · "+e.getInt("cooldown-seconds",12)+" s"});
  }
 }
 @Override public boolean onCommand(CommandSender sender,Command cmd,String alias,String[] args){
  if(!(sender instanceof Player p)){sender.sendMessage("Solo jugadores.");return true;}
  String evolution=CharacterBridge.field(p,"evolution").trim().toLowerCase(Locale.ROOT);
  if(args.length>0&&args[0].equalsIgnoreCase("choose")){
   if(args.length!=2){p.sendMessage("§eUso: /evolution choose <id>");return true;}
   if(!CharacterBridge.chooseEvolution(p,args[1])){p.sendMessage("§cEsa evolución no está disponible para tu clase actual.");return true;}
   p.sendMessage("§dEvolución seleccionada: §f"+args[1]);return true;
  }
  if(args.length>0&&args[0].equalsIgnoreCase("clear")){
   if(!CharacterBridge.clearEvolution(p)){p.sendMessage("§cNo se pudo limpiar la evolución.");return true;}
   p.sendMessage("§7Evolución eliminada.");return true;
  }
  if(args.length==0||args[0].equalsIgnoreCase("info")){
   p.sendMessage("§dEvolucion: "+(evolution.isBlank()?"ninguna":evolution)+" §7| /evolution skill");
   if(!evolution.isBlank()){ConfigurationSection info=config.getConfigurationSection("skills."+evolution);if(info!=null)p.sendMessage("§7Habilidad: "+info.getString("name",evolution)+" | Energia "+info.getInt("cost",20)+" | Espera "+info.getInt("cooldown-seconds",12)+"s");}
   return true;
  }
  if(!args[0].equalsIgnoreCase("skill")){p.sendMessage("§7Uso: /evolution info | choose <id> | clear | skill");return true;}
  if(evolution.isBlank()){p.sendMessage("§cPrimero debes evolucionar tu clase.");return true;}
  ConfigurationSection skill=config.getConfigurationSection("skills."+evolution);
  if(skill==null){p.sendMessage("§cEsta evolucion no tiene habilidad configurada.");return true;}
  if(!CharacterBridge.validateWeapon(p))return true;
  long now=System.currentTimeMillis(),until=cooldown.getOrDefault(p.getUniqueId(),0L);
  if(until>now){p.sendMessage("§7Espera "+((until-now+999)/1000)+"s.");return true;}
  UUID id=p.getUniqueId();
  long last=energyTick.getOrDefault(id,now);
  double current=Math.min(100,energy.getOrDefault(id,100d)+Math.min(86400,Math.max(0,now-last)/1000d)*5);
  energy.put(id,current);energyTick.put(id,now);
  int cost=Math.max(1,Math.min(60,skill.getInt("cost",20)));
  if(current<cost){p.sendMessage("§cEnergia de evolucion insuficiente: "+(int)current+"/"+cost);return true;}
  String effect=skill.getString("effect","damage");
  boolean hostile=Set.of("damage","slow","weakness","knockback").contains(effect);
  LivingEntity target=null;
  if(hostile){
   org.bukkit.util.RayTraceResult ray=p.getWorld().rayTraceEntities(p.getEyeLocation(),p.getEyeLocation().getDirection(),12,.4,e->{
    if(!(e instanceof LivingEntity living)||e==p||e.isDead()||e.isInvulnerable())return false;
    // Respect NPC frameworks and protected model entities before applying any effects.
    if(e.hasMetadata("NPC")||e.hasMetadata("CitizensNPC")||e.hasMetadata("protected"))return false;
    if(e instanceof ArmorStand||e instanceof Villager||e instanceof WanderingTrader||
       e instanceof Tameable||e instanceof AbstractHorse)return false;
    if(e instanceof Player other){
     if(other.getGameMode()==GameMode.SPECTATOR||other.getGameMode()==GameMode.CREATIVE)return false;
     if(!config.getBoolean("settings.allow-pvp",true)||!p.getWorld().getPVP())return false;
     org.bukkit.scoreboard.Team own=p.getScoreboard().getEntryTeam(p.getName());
     org.bukkit.scoreboard.Team theirs=other.getScoreboard().getEntryTeam(other.getName());
     return own==null||theirs==null||!own.getName().equals(theirs.getName());
    }
    return config.getBoolean("settings.allow-neutral-targets",true)||e instanceof Monster;
   });
   if(ray==null||!(ray.getHitEntity() instanceof LivingEntity living)||!p.hasLineOfSight(living)){p.sendMessage("§cApunta a una criatura visible.");return true;}
   target=living;
   if(target instanceof Player&&(!config.getBoolean("settings.allow-pvp",true)||!p.getWorld().getPVP())){p.sendMessage("§cPVP desactivado.");return true;}
  }
  int value=stat(p,skill.getString("stat","strength"));
  int level=CharacterBridge.level(p);
  int mastery=level>=60?3:level>=40?2:1;
  int power=Math.max(1,Math.min(8,skill.getInt("power",3)));
  double scaled=Math.min(9,power+value*.08+(mastery-1)*.5);
  int ticks=Math.min(160,40+power*20+(mastery-1)*10);
  if(hostile && !CharacterBridge.combat(p,target,effect.equals("damage")?"dealSkillDamage":"permittedEffect",scaled)){p.sendMessage("§eObjetivo protegido.");return true;}
  switch(effect){
   case "damage" -> {}
   case "slow" -> {if(target!=null)target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,ticks,Math.min(2,power/3)));}
   case "weakness" -> {if(target!=null)target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS,ticks,Math.min(2,power/3)));}
   case "knockback" -> {if(target!=null){Vector v=target.getLocation().toVector().subtract(p.getLocation().toVector());if(v.lengthSquared()>.001){v.normalize().multiply(Math.min(1.1,.4+value*.01)).setY(.25);target.setVelocity(v);}}}
   case "shield" -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,ticks,0));
   case "heal" -> p.setHealth(Math.min(p.getMaxHealth(),p.getHealth()+scaled));
   case "speed" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,ticks,Math.min(1,power/4)));
   default -> {p.sendMessage("§cEfecto no permitido.");return true;}
  }
  // Evolution discipline gives an additional bounded signature effect.
  // All hostile effects are applied only to an already validated target.
  String discipline=skill.getString("discipline","").toLowerCase(Locale.ROOT);
  if(target!=null){
   switch(discipline){
    case "fuego" -> {if(new org.bukkit.event.entity.EntityCombustByEntityEvent(p,target,1.5f).callEvent())target.setFireTicks(Math.max(target.getFireTicks(),30));}
    case "hielo" -> target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,35,0));
    case "rayo" -> target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,50,0));
    case "oscuro" -> target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS,35,0));
    case "naturaleza" -> target.addPotionEffect(new PotionEffect(PotionEffectType.POISON,30,0));
    case "espiritual" -> target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,45,0));
    default -> {}
   }
  }else{
   switch(discipline){
    case "divino" -> p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION,60,0));
    case "defensa" -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,40,0));
    case "arcano" -> p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE,60,0));
    case "alquimia" -> p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE,60,0));
    case "ilusiones" -> p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,35,0));
    default -> {}
   }
  }
  energy.put(id,current-cost);
  cooldown.put(p.getUniqueId(),now+Math.max(3,Math.min(60,skill.getInt("cooldown-seconds",12)))*1000L);
  Location loc=(target==null?p:target).getLocation().clone().add(0,1,0);
  int count=Math.max(1,Math.min(32,Math.min(Math.max(1,config.getInt("settings.max-particles",24)),Math.max(4,skill.getInt("particles",16)))));
  int seed=Math.abs(evolution.hashCode()%360);
  Particle.DustOptions dust=new Particle.DustOptions(Color.fromRGB(70+(seed%160),80+((seed*3)%150),90+((seed*7)%140)),1f);
  for(int i=0;i<count;i++){double a=i*2*Math.PI/count;loc.getWorld().spawnParticle(Particle.DUST,loc.clone().add(Math.cos(a)*1.1,Math.sin(a*2)*.3,Math.sin(a)*1.1),1,0,0,0,0,dust);}
  p.getWorld().playSound(p.getLocation(),Sound.BLOCK_AMETHYST_BLOCK_CHIME,.55f,1.05f);
  p.sendMessage("§d✦ "+skill.getString("name",evolution)+" §7| Maestria "+mastery+"/3 | "+skill.getString("stat","strength")+" "+value);
  return true;
 }
 @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args){
  if(args.length==1)return List.of("info","choose","clear","skill").stream().filter(x->x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
  if(args.length==2&&args[0].equalsIgnoreCase("choose")){ConfigurationSection root=config.getConfigurationSection("skills");if(root==null)return List.of();return root.getKeys(false).stream().filter(id->CharacterBridge.chooseEvolutionPreview(sender,id)).filter(id->id.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();}
  return List.of();
 }
}

