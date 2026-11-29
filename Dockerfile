# Imagen de ms-eventos (despliegue con Docker, por ejemplo en Render)
# Etapa 1: compila el JAR con el Maven Wrapper del proyecto (sin pruebas: necesitan la base de datos)
FROM eclipse-temurin:25-jdk AS compilar
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B package -DskipTests

# Etapa 2: solo el JRE y el JAR (imagen mas chica)
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=compilar /app/target/ms-eventos-0.0.1-SNAPSHOT.jar app.jar
# Memoria: usa hasta el 75% de la del contenedor (Render gratis da 512 MB)
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
# El puerto real lo pone el proveedor en PORT (application.properties: server.port=${PORT:8083})
EXPOSE 8083
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
