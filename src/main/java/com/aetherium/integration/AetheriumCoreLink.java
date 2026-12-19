package com.aetherium.integration;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;

/** Optional reflection-only bridge; CHARACTERS remains functional without CORE. */
public final class AetheriumCoreLink implements AutoCloseable {
    private final JavaPlugin owner;
    private Object registry, module;
    private Class<?> registryType, moduleType;
    private AetheriumCoreLink(JavaPlugin owner) { this.owner = owner; }

    public static AetheriumCoreLink connect(JavaPlugin owner, String moduleId) {
        AetheriumCoreLink link = new AetheriumCoreLink(owner);
        Plugin core = owner.getServer().getPluginManager().getPlugin("AetheriumCore");
        if (core == null || !core.isEnabled()) {
            owner.getLogger().info("AETHERIUM-CORE no detectado; " + moduleId + " funciona de forma independiente.");
            return link;
        }
        try {
            ClassLoader loader = core.getClass().getClassLoader();
            Class<?> api = Class.forName("io.aetherium.api.AetheriumModule", true, loader);
            Class<?> descriptorApi = Class.forName("io.aetherium.api.ModuleDescriptor", true, loader);
            Class<?> platformApi = Class.forName("io.aetherium.api.ModulePlatform", true, loader);
            Class<?> registryApi = Class.forName("io.aetherium.api.ModuleRegistry", true, loader);
            @SuppressWarnings({"rawtypes", "unchecked"})
            Object paper = Enum.valueOf((Class<? extends Enum>) platformApi.asSubclass(Enum.class), "PAPER");
            Constructor<?> constructor = descriptorApi.getConstructor(
                    String.class, String.class, platformApi, String.class, List.class);
            Object descriptor = constructor.newInstance(
                    moduleId, owner.getDescription().getVersion(), paper, "^0.4.0", List.of());
            InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
                case "descriptor" -> descriptor;
                case "onEnable", "onDisable" -> null;
                case "toString" -> "AETHERIUM module " + moduleId;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == (args == null ? null : args[0]);
                default -> throw new UnsupportedOperationException(method.getName());
            };
            Object provider = Proxy.newProxyInstance(loader, new Class<?>[]{api}, handler);
            Object manager = owner.getServer().getServicesManager().load(registryApi);
            if (manager == null) throw new IllegalStateException("CORE no publicó ModuleRegistry");
            registryApi.getMethod("register", api).invoke(manager, provider);
            try { registryApi.getMethod("enableAll").invoke(manager); }
            catch (InvocationTargetException failure) {
                try { registryApi.getMethod("unregister", api).invoke(manager, provider); }
                catch (ReflectiveOperationException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
            link.registry = manager; link.module = provider;
            link.registryType = registryApi; link.moduleType = api;
            owner.getLogger().info("Conectado a AETHERIUM-CORE como " + moduleId + ".");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            owner.getLogger().warning("Conexión CORE no disponible para " + moduleId + ": "
                    + rootMessage(failure) + ". Se mantiene el modo independiente.");
        }
        return link;
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    @Override public void close() {
        if (registry == null || module == null) return;
        try { registryType.getMethod("unregister", moduleType).invoke(registry, module); }
        catch (ReflectiveOperationException | RuntimeException failure) {
            owner.getLogger().warning("No se pudo desregistrar de CORE: " + rootMessage(failure));
        } finally { registry = null; module = null; registryType = null; moduleType = null; }
    }
}
