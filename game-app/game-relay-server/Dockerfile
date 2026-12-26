FROM eclipse-temurin:25-jre

EXPOSE 6000

RUN useradd --system relay

# logback.xml is not part of the jar, because the game has the relay on its classpath
# and a logback.xml of its own.
COPY --chmod=644 logback.xml build/libs/game-relay-server-all.jar /app/

USER relay

# No shell in between, so that java is PID 1 and gets the SIGTERM of 'docker stop'.
# When memory runs out, Java ends at once, and so the container, which can then be restarted.
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-Dlogback.configurationFile=/app/logback.xml", "-jar", "/app/game-relay-server-all.jar"]
