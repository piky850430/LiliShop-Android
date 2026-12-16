# Lili Shop para Android — prototipo 0.1

Proyecto Android nativo en Kotlin, en español, con Android 11 o superior (API 30+).

## Funciones incluidas en este prototipo
- Registro local de productos.
- Categorías de la tienda.
- Artículos nuevos y de segunda mano.
- Cálculo inicial del precio a partir del costo y un recargo.
- Almacenamiento local en el teléfono.

## Lo que todavía NO está implementado
Esta entrega NO es todavía el sistema completo de Lili Shop. No incluye:
- Conexión ni sincronización entre el teléfono Samsung administrador y el teléfono vendedor.
- Servidor por Wi-Fi/hotspot o Internet.
- Usuarios, contraseñas, permisos y auditoría.
- Punto de venta completo, caja, promociones, nómina, gastos, impuestos, reservas, informes y comprobantes.
- Copias de seguridad cifradas.

No usar este prototipo como sistema único para operar la tienda ni como registro financiero definitivo.

## Cómo generar un APK de prueba con GitHub
1. Sube el contenido de esta carpeta al nivel principal (raíz) del repositorio `LiliShop-Android`. Deben quedar `settings.gradle`, `build.gradle`, la carpeta `app` y la carpeta `.github` directamente en la raíz del repositorio.
2. En GitHub abre la pestaña **Actions**.
3. Selecciona **Generar APK de prueba de Lili Shop**.
4. Pulsa **Run workflow** si no comenzó automáticamente.
5. Cuando termine correctamente, abre esa ejecución y descarga el artefacto **LiliShop-APK-prueba**.
6. Dentro del artefacto estará `app-debug.apk`, que se puede instalar en teléfonos Android compatibles.

El APK de depuración es para pruebas. No es una versión final firmada para distribución.

## Requisitos de compilación
- Android Gradle Plugin 8.7.3.
- Gradle 8.9.
- Java 17.
- Android SDK Platform 35.
