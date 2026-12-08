# Uroflujómetro — aplicación Android

Aplicación móvil del uroflujómetro gravimétrico portátil desarrollado como Trabajo Final de Grado de Ingeniería Biomédica. Su diseño se describe en el capítulo 8 de la tesis.

**Versión final:** 1.2.7 (versionCode 10)

> Demostrador tecnológico. Los resultados no constituyen un diagnóstico clínico, y la aplicación no clasifica los estudios.

## Qué hace

- Se conecta por Bluetooth Low Energy al dispositivo (ESP32 + HX711 + celda de carga de 1 kg). Busca los dispositivos cuyo nombre empieza con «Uroflujometro» y pide un MTU de 185.
- Envía los comandos de tara, inicio y detención, y muestra la curva de flujo Q(t) en tiempo real.
- Presenta los parámetros que calcula el firmware (mensaje `RESUMEN`): volumen miccionado, Qmax, Qavg, tiempo de flujo, tiempo de micción y tiempo al Qmax. Solo si ese mensaje no llega, porque se detuvo la medición o se cortó la conexión, los calcula a partir de las muestras recibidas.
- Avisa cuando el volumen es menor que 150 ml (estudio no evaluable).
- Guarda los perfiles de pacientes y los estudios con todas sus muestras en una base de datos local (Room), y muestra el historial y la evolución del Qmax.
- Genera el informe en PDF o como imagen, y exporta los datos en CSV.

## Mensajes que recibe del dispositivo

| Mensaje | Contenido |
|---|---|
| `D,<t>,<masa>,<caudal>` | Tiempo (ms), masa neta (g) y caudal (ml/s) ya procesados por el firmware, unas 10 veces por segundo |
| `RAW,<t>,<cuentas>` | Lectura cruda del HX711; la aplicación la descarta |
| `INICIO,<t>` / `FIN,<t>` | Inicio y fin de la micción detectados por el firmware |
| `RESUMEN,<vol>,<qmax>,<qavg>,<t_flujo>,<t_miccion>,<t_a_qmax>` | Parámetros del estudio |
| `BAT,<V>` / `BAT_BAJA` / `BAT_OK` | Tensión de la batería (cada 5 s) y aviso de carga baja |
| `TARA_EN_CURSO` / `TARA_OK` / `TARA_INESTABLE,<rango>` | Avance y resultado de la tara |
| `MEDICION_INICIADA` / `MEDICION_DETENIDA` | Confirmación de los comandos |
| `HX_ERR,<…>` / `ERR:<motivo>` | Lecturas descartadas por el firmware y comandos rechazados |

Comandos que envía: `TARA`, `INICIAR` y `DETENER`.

El firmware compatible es el definitivo del ESP32, que se publica en el repositorio [codigos-tesis](https://github.com/cotymayer/codigos-tesis) (`firmware/uroflujometro_esp32`).

## Organización del código

Arquitectura MVVM (Vista – Modelo de vista – Modelo):

| Paquete | Contenido |
|---|---|
| `ui/` | Pantallas: inicio de sesión y registro, inicio, conexión, pre-medición, medición, resultados, historial y detalle |
| `viewmodel/` | `AuthViewModel`, `MeasurementViewModel`, `HistoryViewModel` |
| `ble/` | `BleManager` (escaneo, conexión y notificaciones) y `BleDataParser` (decodificación de mensajes) |
| `processing/` | Cálculo de respaldo de los parámetros (`ClinicalParametersCalculator`) |
| `repository/`, `data/` | Base de datos Room: pacientes, estudios y muestras |
| `pdf/` | Informe PDF, imagen y exportación CSV |
| `utils/` | Formatos, gráficos y el umbral de 150 ml (`IcsReference`) |

## Compilar

Requisitos: Android Studio y un teléfono con Android 7.0 (API 24) o superior.

```
./gradlew assembleDebug        # genera el APK
./gradlew testDebugUnitTest    # corre las pruebas unitarias
```
