# surf-api-minestom-console-impl

The console feature of a surf Minestom server: an interactive server console.

A server project switches it on with `withConsole()` in `surfMinestomServer { }`.

The console is PaperMC's [pearl](https://github.com/PaperMC/pearl) (`PearlConsole`). On a
terminal it offers JLine line editing and history; `Ctrl+C` and `Ctrl+D` on an empty line stop the
server. The line `stop` stops it as well, unless the server registers a command of that name.
Without a terminal, such as a hosting panel or `-Dterminal.jline=false`, it reads and writes plain
lines, and the end of the input does not stop the server.

## Logging

Use pearl's appender and converters in `log4j2.xml`, and disable Log4j's own shutdown hook:

```xml
<Configuration status="WARN" shutdownHook="disable">
  <Appenders>
    <PearlConsole name="Console">
      <PatternLayout pattern="%pearlHighlight{[%d{HH:mm:ss} %level]: [%logger{1}]} %msg%n%xEx{full}"/>
    </PearlConsole>
    <RollingRandomAccessFile name="File" fileName="logs/latest.log" filePattern="logs/%d{yyyy-MM-dd}-%i.log.gz">
      <PatternLayout pattern="[%d{HH:mm:ss}] [%t/%level]: [%logger] %pearlStripAnsi{%msg}%n%xEx{full}"/>
      <Policies>
        <SizeBasedTriggeringPolicy size="50 MB"/>
      </Policies>
    </RollingRandomAccessFile>
  </Appenders>
  <Loggers>
    <Root level="info">
      <AppenderRef ref="Console"/>
      <AppenderRef ref="File"/>
    </Root>
  </Loggers>
</Configuration>
```

The Gradle plugin writes this configuration unless the project ships its own `log4j2.xml`.

## Shutdown

`ConsoleShutdown.disableDefaultHooks()` has to run before logging starts. The module's
`ConsoleShutdownAgent` does it as a delegate agent of the server jar. The server's shutdown hook
calls `ConsoleShutdown.shutdown()` after the server has stopped.

## Native access

The terminal provider `jline-terminal-ffm` needs native access. The Gradle plugin writes
`Enable-Native-Access: ALL-UNNAMED` into the manifest of the server jar. Start a server that is not
launched with `java -jar` with `--enable-native-access=ALL-UNNAMED`.

pearl is published on `https://repo.papermc.io/repository/maven-public/`, not on Maven Central.
Restrict that repository to the group `io.papermc.pearl`.
