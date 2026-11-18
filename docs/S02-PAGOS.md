# S02 - Pagos e integración con S01 Facturas

Estado al 17/11/2026. S01 corresponde a Javier y S02 a Alejandro.

## Operaciones

- POST /facturas: emitir una mensual (importe omitido) o adicional (importe informado).
- GET /facturas y GET /facturas/{id}: consultar, filtrar y navegar hacia contrato/pago.
- PATCH /facturas/{id}/estado: solamente permite anular; PAGADA se establece por un pago.
- POST /pagos: registrar un pago completo, sin pagos parciales.
- GET /pagos/{id} y GET /pagos?facturaId=...: consultar pagos.

## Modelo y reglas compartidas

Se conserva la entidad de Javier: periodo String AAAA-MM, mensual boolean, importe DECIMAL(12,2). El JSON de emisión usa FacturaRequest; no se utiliza el DTO antiguo EmitirFacturaRequest. Importe informado debe ser positivo, con hasta dos decimales y dentro del tamaño de la columna.

No se agrega version solo para satisfacer un test anterior. Las pruebas de rollback verifican el estado y la ausencia del pago, que son las garantías de negocio.

Una factura nueva se guarda PENDIENTE. VENCIDA se calcula por fecha tanto en consultas como en filtros. Se siguen admitiendo y mostrando correctamente datos anteriores con VENCIDA persistida. Facturas y Pagos usan el Clock configurado en FechaConfig.

FacturaPagoService es el único punto de conexión que utiliza Pagos para obtener una factura bloqueada, verificar que admita pago y marcarla PAGADA. Ambas operaciones participan en la transacción abierta por PagoService: si falla cualquier escritura, se revierten pago y cambio de estado.

Se mantiene UNIQUE(pagos.factura_id). La fecha de pago debe estar entre emisión y hoy, el interés es obligatorio incluso si vale cero, y el total debe coincidir con importe base más interés. Pagar no exige que el contrato continúe activo.

La anulación bloquea la misma fila que el pago. La emisión bloquea el contrato antes de comprobar si ya tiene mensual no anulada en el período. Así dos operaciones simultáneas no saltean las comprobaciones.

## Pruebas automáticas

Requieren Java 21 o superior y el wrapper Maven del proyecto. No cambian las versiones declaradas en pom.xml.

```powershell
.\mvnw.cmd test
```

El perfil test utiliza H2 en memoria y crea/elimina las tablas. Cada suite tiene su propia base. El reloj común de Facturas y Pagos queda fijado en 07/11/2026 para no depender del día de ejecución. No se conectan a MySQL de desarrollo.

Se cubren: entradas inválidas, fechas, importes, intereses, enlaces, factura anulada/pagada, duplicados, rollback, pagos concurrentes, emisión mensual concurrente, pago contra anulación concurrente, emisión/consulta/pago integrados y filtros de vencimiento.

### MySQL temporal

Para verificar los bloqueos de InnoDB se puede usar EXCLUSIVAMENTE una instancia descartable en 127.0.0.1:13307, con base hogarya_s02_test, usuario root sin contraseña y sin datos de desarrollo. Debe estar creada antes de lanzar:

```powershell
.\mvnw.cmd "-Ds02.mysql=true" "-Dtest=PagoApiTests,FacturaApiTests" test
```

Estas pruebas usan create-drop y borran tablas/datos: nunca cambiar su destino por la base del TP. Al terminar hay que apagar la instancia temporal. La prueba realizada el 17/11/2026 usó MySQL 8.4.13 en un directorio de trabajo separado.

## Pruebas manuales

El script scripts/03-datos-prueba-pagos.sql se adaptó al campo mensual. No borra pagos existentes; revisar los IDs reservados antes de usarlo en una instalación compartida. La colección pruebas/S02-Pagos.postman_collection.json conserva los casos del módulo.

Para verificar S01-S02 desde Swagger: emitir una factura con fechas válidas, consultar su ID, registrar el pago y volver a consultar. Debe quedar PAGADA con enlace al pago. Un segundo pago y una anulación deben devolver 409. Los casos automatizados no necesitan ejecutar scripts SQL manuales.

### Verificación en MySQL tras ejecutar Postman

```sql
SELECT f.id, f.estado, f.importe, p.id AS pago_id,
       p.importe_pagado, p.interes
FROM facturas f
LEFT JOIN pagos p ON p.factura_id = f.id
WHERE f.id IN (9101, 9102, 9103, 9104)
ORDER BY f.id;

SHOW CREATE TABLE pagos;
```

Resultado esperado:
- 9101: PAGADA, base 250000, un pago de 250000 e interés 0.
- 9102: PAGADA, base 250000, un pago de 255000 e interés 5000.
- 9103: ANULADA, sin pago.
- 9104: PENDIENTE en almacenamiento, sin pago; su estado efectivo dependerá
  de la fecha al consultar por S01.
- Tabla pagos: restricción única sobre factura_id.

Para repetir manualmente los casos de la colección, primero iniciar la aplicación con la configuración local, revisar los contratos e IDs reservados y ejecutar 02-datos-contratos.sql y 03-datos-prueba-pagos.sql en el entorno destinado a esas pruebas. Importar la colección y ejecutar en orden con baseUrl=http://localhost:8080. Un POST desde Swagger o Postman guarda datos reales. Reejecutar el script no reinicia pagos existentes: para repetir altas desde cero se utiliza una base de prueba nueva.

## Resultado de la validación del 17/11/2026

- Suite completa: 70 pruebas aprobadas en H2, sin errores ni fallos; incluye los seis casos de informes.
- Facturas y Pagos: 46 pruebas aprobadas en MySQL 8.4.13 temporal, incluidos rollback y los tres escenarios concurrentes.
- Se usó el JDK 25 de STS compilando con release 21, sin cambiar pom.xml.
- La instancia temporal se apagó al finalizar. No se modificó la base MySQL habitual del TP.
