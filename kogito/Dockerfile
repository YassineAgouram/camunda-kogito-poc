FROM eclipse-temurin:17-jre-alpine
LABEL maintainer="poc-migration-team"
LABEL description="Kogito Loan Approval Process - Target Engine (Quarkus)"

RUN addgroup -S appgroup && adduser -S appuser -G appgroup
WORKDIR /app

# Quarkus fast-jar layout
COPY target/quarkus-app/lib/ /app/lib/
COPY target/quarkus-app/*.jar /app/
COPY target/quarkus-app/app/ /app/app/
COPY target/quarkus-app/quarkus/ /app/quarkus/
RUN chown -R appuser:appgroup /app

USER appuser

EXPOSE 8080
ENV JAVA_OPTS="-Xms256m -Xmx512m -Djava.security.egd=file:/dev/./urandom"
ENTRYPOINT ["java", \
  "-Xms256m", "-Xmx512m", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-jar", "quarkus-run.jar"]
