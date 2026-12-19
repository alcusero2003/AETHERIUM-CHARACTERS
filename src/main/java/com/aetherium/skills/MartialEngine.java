package com.aetherium.skills;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;
import java.io.File;
import java.util.*;

/** Bounded martial ability executor. All Bukkit calls run on the server thread. */
public final class MartialEngine implements CommandExecutor,TabCompleter,Listener {
 private final JavaPlugin plugin;
 private YamlConfiguration config;
 private final Map<UUID,Double> stamina=new HashMap<>();
 private final Map<UUID,Long> regen=new HashMap<>();
 private final Map<UUID,Map<String,Long>> cooldown=new HashMap<>();
 public MartialEngine(JavaPlugin plugin){this.plugin=plugin;reload();}
 public void reload(){File f=new File(plugin.getDataFolder(),"abilities.yml");if(!f.exists())plugin.saveResource("abilities.yml",false);config=YamlConfiguration.loadConfiguration(f);}
 @EventHandler public void quit(PlayerQuitEvent e){UUID id=e.getPlayer().getUniqueId();stamina.remove(id);regen.remove(id);cooldown.remove(id);}
 double stamina(Player p){UUID id=p.getUniqueId();long now=System.currentTimeMillis();double v=Math.min(100,stamina.getOrDefault(id,100d)+Math.max(0,now-regen.getOrDefault(id,now))/1000d*6);stamina.put(id,v);regen.put(id,now);return v;}

 void catalog(Player p,List<String[]> rows){
  var root=config.getConfigurationSection("abilities");
  if(root==null)return;
  for(String id:root.getKeys(false)){
   var s=root.getConfigurationSection(id);
   if(s==null||!s.getBoolean("enabled",false))continue;
   String family=s.getString("role","");
   rows.add(new String[]{"ability:"+id,s.getString("name",id),String.valueOf(CharacterBridge.martialAllowed(p,family)),
    family+" · "+s.getString("effect",""),"Coste "+s.getInt("stamina-cost",15)+" · "+s.getInt("cooldown-ticks",80)/20.0+" s"});
  }
 }
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
  if(!(sender instanceof Player p)){sender.sendMessage("Solo jugadores.");return true;}
  if(args.length==0||args[0].equalsIgnoreCase("list")){
   ConfigurationSection root=config.getConfigurationSection("abilities");
   p.sendMessage("§6Habilidades: "+(root==null?"ninguna":String.join(", ",root.getKeys(false)))+" §7| /ability <id> | /ability stamina");return true;
  }
  if(args[0].equalsIgnoreCase("stamina")){p.sendMessage("§eResistencia: "+(int)stamina(p)+"/100");return true;}
  String id=args[0].toLowerCase(Locale.ROOT);ConfigurationSection s=config.getConfigurationSection("abilities."+id);
  if(s==null||!s.getBoolean("enabled",false)){p.sendMessage("§cHabilidad inexistente.");return true;}
  String role=s.getString("role",""),effect=s.getString("effect","damage");
  if(!CharacterBridge.martialAllowed(p,role)){p.sendMessage("§cTu clase no puede utilizar esta tecnica.");return true;}
  if(!CharacterBridge.validateWeapon(p))return true;
  long now=System.currentTimeMillis();Map<String,Long> cds=cooldown.computeIfAbsent(p.getUniqueId(),k->new HashMap<>());
  if(cds.getOrDefault(id,0L)>now){p.sendMessage("§7Enfriamiento: "+((cds.get(id)-now+999)/1000)+"s");return true;}
  int cost=Math.max(0,Math.min(100,s.getInt("stamina-cost",20)));
  if(stamina(p)<cost){p.sendMessage("§cResistencia insuficiente.");return true;}
  boolean hostile=List.of("damage","slow","weakness","knockback").contains(effect);
  LivingEntity target=null;
  if(hostile){
   double range=Math.max(2,Math.min(16,config.getDouble("settings.max-range",12)));
   org.bukkit.util.RayTraceResult ray=p.getWorld().rayTraceEntities(p.getEyeLocation(),p.getEyeLocation().getDirection(),range,.55,e->{
   if(!(e instanceof LivingEntity)||e==p||e.isDead()||e.isInvulnerable()||
      e.hasMetadata("NPC")||e.hasMetadata("CitizensNPC")||e.hasMetadata("protected")||
      e instanceof ArmorStand||e instanceof Villager||e instanceof WanderingTrader||
      e instanceof Tameable||e instanceof AbstractHorse)return false;
   if(e instanceof Player other){
    if(other.getGameMode()==GameMode.CREATIVE||other.getGameMode()==GameMode.SPECTATOR)return false;
    if(!config.getBoolean("settings.allow-pvp",true)||!p.getWorld().getPVP())return false;
    org.bukkit.scoreboard.Team a=p.getScoreboard().getEntryTeam(p.getName());
    org.bukkit.scoreboard.Team b=other.getScoreboard().getEntryTeam(other.getName());
    return a==null||b==null||!a.getName().equals(b.getName());
   }
   return config.getBoolean("settings.allow-neutral-targets",true)||e instanceof Monster;
  });
   if(ray!=null&&ray.getHitEntity() instanceof LivingEntity living&&p.hasLineOfSight(living))target=living;
   if(target==null){p.sendMessage("§7Necesitas apuntar a una criatura.");return true;}
   if(target instanceof Player&&(!config.getBoolean("settings.allow-pvp",true)||!p.getWorld().getPVP())){p.sendMessage("§cPVP desactivado.");return true;}
  }
  if(target!=null&&target!=p&&(effect.equals("damage")||java.util.Set.of("weakness","slow","knockback").contains(effect))){
   if(!CharacterBridge.combat(p,target,effect.equals("damage")?"dealSkillDamage":"permittedEffect",Math.min(9,s.getInt("power",3)*1.1+CharacterBridge.stat(p,"strength")*.08))){
    p.sendMessage("§eEl objetivo está protegido o el ataque fue rechazado.");return true;
   }
  }
  stamina.put(p.getUniqueId(),stamina(p)-cost);
  cds.put(id,now+Math.max(20,Math.min(1200,s.getInt("cooldown-ticks",100)))*50L);
  execute(p,target,s,effect);
  p.sendMessage("§6✦ "+s.getString("name",id)+" §7(-"+cost+" resistencia)");
  return true;
 }
 private void execute(Player p,LivingEntity target,ConfigurationSection s,String effect){
  Location at=(target==null?p.getLocation():target.getLocation()).clone().add(0,1,0);
  World world=at.getWorld();String role=s.getString("role","espadachin");
  Color color=switch(role){case "arquero"->Color.fromRGB(95,205,110);case "asesino"->Color.fromRGB(138,75,184);case "tanque"->Color.fromRGB(95,160,230);case "lancero"->Color.fromRGB(245,184,77);case "monje"->Color.fromRGB(255,225,135);default->Color.fromRGB(230,230,242);};
  Particle.DustOptions dust=new Particle.DustOptions(color,1.2f);
  int count=Math.max(8,Math.min(60,config.getInt("settings.max-particles-per-use",36)));
  String shape=s.getString("shape","ring");
  for(int i=0;i<count;i++){
   double t=i*Math.PI*2/count;
   double radius=shape.equals("pulse")?1.7:shape.equals("shield")?.85:shape.equals("trail")?i/(double)count*2:1.25;
   double x=Math.cos(t)*radius,z=Math.sin(t)*radius,y=shape.equals("slash")?Math.sin(t)*.8:shape.equals("rain")?1.2-i/(double)count*2:shape.equals("spiral")?i/(double)count*2-1:0;
   world.spawnParticle(Particle.DUST,at.clone().add(x,y,z),1,0,0,0,0,dust);
  }
  world.playSound(at,Sound.ENTITY_PLAYER_ATTACK_SWEEP,.8f,1.15f);
  int power=Math.max(1,Math.min(8,s.getInt("power",3)));
  int duration=Math.max(20,Math.min(300,s.getInt("duration-seconds",3)*20));
  switch(effect){
   case "damage" -> { /* Applied before charging the cast. */ }
   case "slow" -> {if(target!=null)target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,duration,1));}
   case "weakness" -> {if(target!=null)target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS,duration,0));}
   case "knockback" -> {if(target!=null){Vector push=target.getLocation().toVector().subtract(p.getLocation().toVector()).setY(.35);if(push.lengthSquared()>0.001)target.setVelocity(push.normalize().multiply(.8));}}
   case "dash" -> {Vector d=p.getLocation().getDirection().setY(.12);p.setVelocity(d.normalize().multiply(.75));}
   case "shield","resistance" -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,duration,0));
   case "heal" -> p.setHealth(Math.min(p.getMaxHealth(),p.getHealth()+power+CharacterBridge.stat(p,"vitality")*.05));
   case "speed" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,duration,0));
   case "invisibility" -> p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,duration,0));
  }
 }
 @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args){
  if(args.length!=1)return List.of();ConfigurationSection s=config.getConfigurationSection("abilities");if(s==null)return List.of();
  List<String> names=new ArrayList<>(List.of("list","stamina"));for(String id:s.getKeys(false))if(sender instanceof Player p&&CharacterBridge.martialAllowed(p,config.getString("abilities."+id+".role","")))names.add(id);
  return names.stream().filter(x->x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
 }
}

