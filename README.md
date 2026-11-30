# ms-eventos

Microservicio de **Eventos** de EventoITCH (puerto 8083). Registra los eventos, cambia su estado
(PROGRAMADO, EN_RIESGO, MANTENIDO, REPROGRAMADO, CAMBIO_UBICACION, CANCELADO, FINALIZADO), los reprograma
y los cambia de espacio. La fecha y el horario viven en ms-agenda (David); los nombres de categoría,
espacio y organizador se piden a ms-categorias, ms-espacios y ms-usuarios.

Spring Boot 4.1 · Java 25 · PostgreSQL · Eureka · OpenFeign · Spring Security con JWT.
**Despliegue: Docker** (ver `Dockerfile`).

## Correrlo en esta compu

1. Crear la base `eventos_db` en PostgreSQL.
2. Copiar `local.properties.example` como `local.properties` y poner la contraseña de PostgreSQL y el `JWT_SECRET`
   (pedirlo a David por privado). Ese archivo **no se sube** a GitHub.
3. Correr `MsEventosApplication` desde STS, o en la terminal: `.\mvnw spring-boot:run`.
4. Revisar `http://localhost:8083/actuator/health` → `{"status":"UP"}`.

## Variables de entorno (nube)

| Variable | Qué poner |
|---|---|
| `DB_URL` | `jdbc:postgresql://HOST/eventos_db?sslmode=require` (la de la base en la nube) |
| `DB_USERNAME`, `DB_PASSWORD` | Usuario y contraseña de esa base |
| `DB_POOL` | `3` (las bases gratis permiten pocas conexiones) |
| `JWT_SECRET` | La misma de ms-autenticacion (David) |
| `USUARIOS_URL`, `AGENDA_URL` | URL https públicas de ms-usuarios y ms-agenda (sin `/` al final) |
| `EUREKA_ENABLED` | `true` |
| `EUREKA_URL` | `https://eventoitch-eureka.onrender.com/eureka` |
| `EUREKA_PREFER_IP` | `false` |
| `EUREKA_HOSTNAME` | Dirección pública de este servicio, sin `https://` (se tiene después del primer despliegue) |
| `EUREKA_HTTP` / `EUREKA_HTTPS` | `false` / `true` |
| `CORS_ORIGENES` | `https://eventoitch-front.vercel.app,http://localhost:5173` |
| `SHOW_SQL` | `false` |
| `PORT` | Lo pone el proveedor |

Opcionales: `INSCRIPCIONES_URL` y `NOTIFICACIONES_URL` (si no, se buscan en Eureka), `NOTIFICAR_INSCRITOS`, `MODO_INDEPENDIENTE`.

## Desplegado en Render (Docker, gratis)

Direccion: https://ms-eventos-3ros.onrender.com (servicio `ms-eventos`, plan Free, region Oregon).
Usa los servicios de David en la nube: `USUARIOS_URL` y `AGENDA_URL` con sus direcciones publicas.

1. New › Web Service › conectar este repositorio (instalar antes la app de Render en GitHub para la cuenta
   Ro-ob1, *Only select repositories* › `ms-eventos`). Render detecta el `Dockerfile`.
2. Plan **Free**. En *Environment* poner las variables de arriba.
3. *Health Check Path*: `/actuator/health`.
4. Después del primer despliegue, copiar la dirección (`ms-eventos-xxxx.onrender.com`) en `EUREKA_HOSTNAME`.
5. Revisar que aparezca en UP en el Eureka de David: https://eventoitch-eureka.onrender.com.

Render gratis duerme el servicio a los 15 min sin uso; antes de una prueba hay que abrir `/actuator/health` y esperar un minuto.
