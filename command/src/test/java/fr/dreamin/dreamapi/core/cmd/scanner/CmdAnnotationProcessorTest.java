package fr.dreamin.dreamapi.core.cmd.scanner;

import cloud.commandframework.CommandManager;
import cloud.commandframework.annotations.AnnotationParser;
import cloud.commandframework.annotations.CommandMethod;
import cloud.commandframework.execution.CommandExecutionCoordinator;
import cloud.commandframework.internal.CommandRegistrationHandler;
import cloud.commandframework.meta.CommandMeta;
import cloud.commandframework.meta.SimpleCommandMeta;
import fr.dreamin.dreamapi.api.cmd.DreamCmd;
import fr.dreamin.dreamapi.api.dependency.RequiresVersion;
import fr.dreamin.dreamapi.core.service.ServiceAnnotationProcessor;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("CmdAnnotationProcessor Headless Unit Tests (Feature F28)")
class CmdAnnotationProcessorTest {

  @DreamCmd
  public static class ValidTestCmd {
    @CommandMethod("testcmd")
    public void execute(final CommandSender sender) {}
  }

  @DreamCmd
  public static abstract class AbstractCmd {
    @CommandMethod("abstractcmd")
    public void execute(final CommandSender sender) {}
  }

  @DreamCmd
  public interface InterfaceCmd {}

  @DreamCmd
  @RequiresVersion(min = "99.0")
  public static class FutureVersionCmd {
    @CommandMethod("futurecmd")
    public void execute(final CommandSender sender) {}
  }

  private Server originalServer;

  @BeforeEach
  void setUp() throws Exception {
    this.originalServer = Bukkit.getServer();

    final var mockPm = (PluginManager) Proxy.newProxyInstance(
      PluginManager.class.getClassLoader(),
      new Class<?>[]{PluginManager.class},
      (_, _, _) -> null
    );

    final var mockServer = (Server) Proxy.newProxyInstance(
      Server.class.getClassLoader(),
      new Class<?>[]{Server.class},
      (_, method, _) -> {
        if ("getPluginManager".equals(method.getName()))
          return mockPm;
        if ("getLogger".equals(method.getName()))
          return Logger.getLogger("MockServer");
        return null;
      }
    );

    final var serverField = Bukkit.class.getDeclaredField("server");
    serverField.setAccessible(true);
    serverField.set(null, mockServer);
  }

  @AfterEach
  void tearDown() throws Exception {
    final var serverField = Bukkit.class.getDeclaredField("server");
    serverField.setAccessible(true);
    serverField.set(null, this.originalServer);
  }

  private Plugin createMockPlugin() {
    final var logger = Logger.getLogger("MockPluginLogger");
    return (Plugin) Proxy.newProxyInstance(
      Plugin.class.getClassLoader(),
      new Class<?>[]{Plugin.class},
      (_, method, _) -> {
        if ("getLogger".equals(method.getName()))
          return logger;
        if ("getName".equals(method.getName()))
          return "TestPlugin";
        return null;
      }
    );
  }

  private CommandManager<CommandSender> createMockCommandManager() {
    return new CommandManager<>(
      CommandExecutionCoordinator.simpleCoordinator(),
      CommandRegistrationHandler.nullCommandRegistrationHandler()
    ) {
      @Override
      public boolean hasPermission(final @NotNull CommandSender sender, final @NotNull String permission) {
        return true;
      }

      @Override
      public @NotNull CommandMeta createDefaultCommandMeta() {
        return SimpleCommandMeta.empty();
      }
    };
  }

  @Test
  @DisplayName("Should successfully register valid annotated command")
  void testValidCommandRegistration() {
    final var plugin = createMockPlugin();
    final var commandManager = createMockCommandManager();
    final var parser = new AnnotationParser<>(commandManager, CommandSender.class, p -> SimpleCommandMeta.empty());
    final var classes = Set.<Class<?>>of(ValidTestCmd.class);
    final var serviceManager = new ServiceAnnotationProcessor(plugin, classes);
    final var processor = new CmdAnnotationProcessor(plugin, parser, serviceManager, classes);

    assertDoesNotThrow(processor::process);
    assertFalse(commandManager.commands().isEmpty());
    assertTrue(commandManager.commands().stream().anyMatch(c -> "testcmd".equals(c.getArguments().getFirst().getName())));
  }

  @Test
  @DisplayName("Should skip abstract classes and interfaces without failing")
  void testAbstractAndInterfaceCommandsSkipped() {
    final var plugin = createMockPlugin();
    final var commandManager = createMockCommandManager();
    final var parser = new AnnotationParser<>(commandManager, CommandSender.class, p -> SimpleCommandMeta.empty());
    final var classes = Set.<Class<?>>of(AbstractCmd.class, InterfaceCmd.class);
    final var serviceManager = new ServiceAnnotationProcessor(plugin, classes);
    final var processor = new CmdAnnotationProcessor(plugin, parser, serviceManager, classes);

    assertDoesNotThrow(processor::process);
    assertTrue(commandManager.commands().isEmpty());
  }

  @Test
  @DisplayName("Should skip commands with unmet version requirements")
  void testVersionGatedCommandSkipped() {
    final var plugin = createMockPlugin();
    final var commandManager = createMockCommandManager();
    final var parser = new AnnotationParser<>(commandManager, CommandSender.class, p -> SimpleCommandMeta.empty());
    final var classes = Set.<Class<?>>of(FutureVersionCmd.class);
    final var serviceManager = new ServiceAnnotationProcessor(plugin, classes);
    final var processor = new CmdAnnotationProcessor(plugin, parser, serviceManager, classes);

    assertDoesNotThrow(processor::process);
    assertTrue(commandManager.commands().isEmpty());
  }

  @Test
  @DisplayName("Should guard against null annotation parser without throwing NPE")
  void testNullAnnotationParserGuard() {
    final var plugin = createMockPlugin();
    final var classes = Set.<Class<?>>of(ValidTestCmd.class);
    final var serviceManager = new ServiceAnnotationProcessor(plugin, classes);
    final var processor = new CmdAnnotationProcessor(plugin, null, serviceManager, classes);

    assertDoesNotThrow(processor::process);
  }

}
