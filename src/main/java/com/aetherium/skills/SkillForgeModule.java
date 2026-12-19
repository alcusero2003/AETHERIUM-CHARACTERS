package com.aetherium.skills;

import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.ServicePriority;
import com.aetherium.skills.api.AetheriumSkillLoadoutApi;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/**
 * Safe registry administration: template activation, auditing and cross-plugin Bukkit events.
 * No unimplemented gameplay effects are executed when a template is enabled.
 */
public final class SkillForgeModule implements CommandExecutor {
 private final JavaPlugin plugin;
 public SkillForgeModule(JavaPlugin plugin){this.plugin=plugin;}
 public List<String[]> abilityCatalog(org.bukkit.entity.Player player){
  List<String[]> rows=new ArrayList<>();spellEngine.catalog(player,rows);martialEngine.catalog(player,rows);evolutionEngine.catalog(player,rows);return rows;
 }
 private File auditFile;
 public double hudMana(org.bukkit.entity.Player player){
  return Bukkit.isPrimaryThread()&&spellEngine!=null?spellEngine.availableMana(player):-1;
 }
 public double hudStamina(org.bukkit.entity.Player player){
  return Bukkit.isPrimaryThread()&&martialEngine!=null?martialEngine.stamina(player):-1;
 }
 private SpellEngine spellEngine;
 private MartialEngine martialEngine;
 private EvolutionEngine evolutionEngine;
 private SkillLoadoutManager loadoutManager;
 public static final class RegistryChangeEvent extends Event {
  private static final HandlerList HANDLERS=new HandlerList();
  private final String registry,id,actor; private final boolean enabled;
  public RegistryChangeEvent(String registry,String id,String actor,boolean enabled){this.registry=registry;this.id=id;this.actor=actor;this.enabled=enabled;}
  public String getRegistry(){return registry;}
  public String getEntryId(){return id;}
  public String getActor(){return actor;}
  public boolean isEnabled(){return enabled;}
  @Override public HandlerList getHandlers(){return HANDLERS;}
  public static HandlerList getHandlerList(){return HANDLERS;}
 }
 public void enable(){
  plugin.saveDefaultConfig();
  auditFile=new File(plugin.getDataFolder(),"audit.log");
  Objects.requireNonNull(plugin.getCommand("askill")).setExecutor(this);
  spellEngine=new SpellEngine(plugin);
  PluginCommand spellCommand=Objects.requireNonNull(plugin.getCommand("spell"));
  spellCommand.setExecutor(spellEngine);
  spellCommand.setTabCompleter(spellEngine);
  Bukkit.getPluginManager().registerEvents(spellEngine,plugin);
  martialEngine=new MartialEngine(plugin);
  PluginCommand abilityCommand=Objects.requireNonNull(plugin.getCommand("ability"));
  abilityCommand.setExecutor(martialEngine);
  abilityCommand.setTabCompleter(martialEngine);
  Bukkit.getPluginManager().registerEvents(martialEngine,plugin);
  evolutionEngine=new EvolutionEngine(plugin);
  PluginCommand evolutionCommand=Objects.requireNonNull(plugin.getCommand("evolution"));
  evolutionCommand.setExecutor(evolutionEngine);
  evolutionCommand.setTabCompleter(evolutionEngine);
  Bukkit.getPluginManager().registerEvents(evolutionEngine,plugin);
  Bukkit.getPluginManager().registerEvents(new CombatStatsListener(plugin),plugin);
  loadoutManager=new SkillLoadoutManager(plugin);
  PluginCommand skillbar=Objects.requireNonNull(plugin.getCommand("skillbar"));
  skillbar.setExecutor(loadoutManager);
  skillbar.setTabCompleter(loadoutManager);
  Bukkit.getServicesManager().register(AetheriumSkillLoadoutApi.class,loadoutManager,plugin,ServicePriority.Normal);
  Bukkit.getPluginManager().registerEvents(new PartySynergy(plugin),plugin);
  PartyAbilities partyAbilities=new PartyAbilities(plugin);
  Objects.requireNonNull(plugin.getCommand("partyability")).setExecutor(partyAbilities);
  Bukkit.getPluginManager().registerEvents(partyAbilities,plugin);
  plugin.getLogger().info("Skill-Forge: "+entries().size()+" plantillas registradas");
 }
 public List<String> entries(){
  ConfigurationSection s=plugin.getConfig().getConfigurationSection("skills");
  return s==null?List.of():List.copyOf(s.getKeys(false));
 }
 public List<String> enabledEntries(){
  List<String> list=new ArrayList<>();
  for(String id:entries())if(plugin.getConfig().getBoolean("skills."+id+".enabled",false))list.add(id);
  return List.copyOf(list);
 }
 private void audit(String actor,String action,String id){
  String line=Instant.now()+" | "+actor.replaceAll("[\\r\\n|]","_")+" | "+action+" | "+id+System.lineSeparator();
  try {Files.writeString(auditFile.toPath(),line,StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
  catch(IOException e){plugin.getLogger().warning("Audit log error: "+e.getMessage());}
 }
 private void backup() throws IOException {
  File source=new File(plugin.getDataFolder(),"config.yml");
  if(!source.exists())return;
  File dir=new File(plugin.getDataFolder(),"backups");
  Files.createDirectories(dir.toPath());
  Path target=dir.toPath().resolve("config-"+System.currentTimeMillis()+".yml");
  Files.copy(source.toPath(),target,StandardCopyOption.REPLACE_EXISTING);
  File[] files=dir.listFiles((d,n)->n.startsWith("config-")&&n.endsWith(".yml"));
  if(files!=null&&files.length>10){Arrays.sort(files,Comparator.comparingLong(File::lastModified));for(int i=0;i<files.length-10;i++)files[i].delete();}
 }
 public void disable(){
  if(loadoutManager!=null) Bukkit.getServicesManager().unregister(AetheriumSkillLoadoutApi.class,loadoutManager);
 }
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
  if(!sender.hasPermission("aetherium.skills.admin")){sender.sendMessage("Sin permiso.");return true;}
  if(args.length==0){sender.sendMessage("/askill list | active | status | info <id> | enable <id> | disable <id> | reload");return true;}
  String action=args[0].toLowerCase(Locale.ROOT);
  switch(action){
   case "list" -> sender.sendMessage("Plantillas: "+entries());
   case "active" -> sender.sendMessage("Activas: "+enabledEntries());
   case "status" -> sender.sendMessage("Total: "+entries().size()+" | Activas: "+enabledEntries().size()+" | Inactivas: "+(entries().size()-enabledEntries().size()));
   case "reload" -> {plugin.reloadConfig();spellEngine.reload();martialEngine.reload();evolutionEngine.reload();loadoutManager.reload();audit(sender.getName(),"reload","config");sender.sendMessage("Configuracion recargada.");}
   case "info","enable","disable" -> {
    if(args.length!=2){sender.sendMessage("Indica un ID.");return true;}
    String id=args[1];
    if(!entries().contains(id)){sender.sendMessage("ID inexistente.");return true;}
    String path="skills."+id;
    if(action.equals("info")){
     sender.sendMessage(id+": "+plugin.getConfig().getString(path+".description","Sin descripcion")+" | enabled="+plugin.getConfig().getBoolean(path+".enabled",false));
     return true;
    }
    boolean enabled=action.equals("enable");
    if(plugin.getConfig().getBoolean(path+".enabled",false)==enabled){sender.sendMessage("Ya tiene ese estado.");return true;}
    try {backup();}
    catch(IOException e){sender.sendMessage("Error al crear copia de seguridad; no se realizaron cambios.");plugin.getLogger().warning(e.getMessage());return true;}
    plugin.getConfig().set(path+".enabled",enabled);
    plugin.saveConfig();
    audit(sender.getName(),action,id);
    Bukkit.getPluginManager().callEvent(new RegistryChangeEvent("skills",id,sender.getName(),enabled));
    sender.sendMessage("Plantilla "+id+" "+(enabled?"activada":"desactivada")+". No ejecuta funciones avanzadas hasta implementar su motor.");
   }
   default -> sender.sendMessage("Subcomando desconocido.");
  }
  return true;
 }
}

