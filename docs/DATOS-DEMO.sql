-- HogarYA / DAOS - Datos para una demo de S01, S02, S03 y S04.
-- 1. Arrancar la aplicacion actual una vez para que Hibernate cree las tablas.
-- 2. Abrir este archivo en MySQL Workbench, conectado al MySQL del TP.
-- 3. Ejecutar TODO el archivo en la misma conexion (incluidos los SET).
-- 4. Revisar los resultados finales: contienen IDs, endpoints y JSON de ejemplo.
--
-- Cada ejecucion CREA UNA TANDA NUEVA. No borra, reinicia ni modifica datos previos.
-- Los IDs son automaticos: no usar los IDs fijos de las guias anteriores.
-- Si algun INSERT falla, ejecutar ROLLBACK y corregir el problema antes de continuar.
-- No continuar manualmente hasta COMMIT si hubo un error.
-- Este script prepara fixtures; durante la demo registrar pagos/informes por la API.

USE `02-GarroneGunsettLozaTolaba`;

-- Misma referencia horaria que usa la aplicacion en Argentina.
SET @demo_hoy = DATE(UTC_TIMESTAMP() - INTERVAL 3 HOUR);
SET @demo_inicio_mes = DATE_SUB(@demo_hoy, INTERVAL (DAY(@demo_hoy) - 1) DAY);
SET @demo_periodo = DATE_FORMAT(@demo_hoy, '%Y-%m');
SET @demo_ayer = DATE_SUB(@demo_hoy, INTERVAL 1 DAY);
SET @demo_alta = TIMESTAMP(DATE_SUB(@demo_hoy, INTERVAL 2 DAY), '09:00:00');
SET @demo_proceso = DATE_ADD(@demo_alta, INTERVAL 1 HOUR);
SET @demo_resolucion = DATE_ADD(@demo_alta, INTERVAL 2 HOUR);

START TRANSACTION;

-- Contrato activo: sirve para emitir una mensual en S01 y registrar incidentes en S03.
-- Empieza un mes antes, asi las facturas vencidas y el historial tambien son coherentes.
INSERT INTO contratos
    (fecha_inicio, duracion_meses, importe_mensual, dia_vencimiento, estado, eliminado)
VALUES (DATE_SUB(@demo_inicio_mes, INTERVAL 1 MONTH), 24, 250000.00, 10, 'ACTIVO', FALSE);
SET @demo_contrato = LAST_INSERT_ID();

-- Contrato finalizado: permite mostrar el rechazo de una nueva factura o incidente.
INSERT INTO contratos
    (fecha_inicio, duracion_meses, importe_mensual, dia_vencimiento, estado, eliminado)
VALUES (DATE_SUB(@demo_inicio_mes, INTERVAL 24 MONTH), 12, 180000.00, 10, 'FINALIZADO', FALSE);
SET @demo_contrato_finalizado = LAST_INSERT_ID();

-- Las cuatro facturas son adicionales (mensual=FALSE).
-- Por eso no impiden demostrar la emision mensual de S01 para el contrato activo.
INSERT INTO facturas
    (contrato_id, periodo, mensual, concepto, fecha_emision, fecha_vencimiento, importe, estado)
VALUES (@demo_contrato, @demo_periodo, FALSE, 'DEMO - Pago completo sin interes',
    @demo_hoy, DATE_ADD(@demo_hoy, INTERVAL 10 DAY), 250000.00, 'PENDIENTE');
SET @demo_factura_pendiente = LAST_INSERT_ID();

-- En la base queda PENDIENTE; S01 la muestra VENCIDA por su fecha de vencimiento.
INSERT INTO facturas
    (contrato_id, periodo, mensual, concepto, fecha_emision, fecha_vencimiento, importe, estado)
VALUES (@demo_contrato, DATE_FORMAT(@demo_ayer, '%Y-%m'), FALSE, 'DEMO - Vencida para pago con interes',
    DATE_SUB(@demo_hoy, INTERVAL 10 DAY), @demo_ayer, 250000.00, 'PENDIENTE');
SET @demo_factura_vencida = LAST_INSERT_ID();

INSERT INTO facturas
    (contrato_id, periodo, mensual, concepto, fecha_emision, fecha_vencimiento, importe, estado)
VALUES (@demo_contrato, @demo_periodo, FALSE, 'DEMO - Anulada para rechazo de pago',
    @demo_hoy, DATE_ADD(@demo_hoy, INTERVAL 10 DAY), 250000.00, 'ANULADA');
SET @demo_factura_anulada = LAST_INSERT_ID();

INSERT INTO facturas
    (contrato_id, periodo, mensual, concepto, fecha_emision, fecha_vencimiento, importe, estado)
VALUES (@demo_contrato, @demo_periodo, FALSE, 'DEMO - Pagada para consultas y rechazo de duplicado',
    @demo_hoy, DATE_ADD(@demo_hoy, INTERVAL 10 DAY), 250000.00, 'PAGADA');
SET @demo_factura_pagada = LAST_INSERT_ID();

INSERT INTO pagos (factura_id, fecha_pago, medio_pago, importe_pagado, interes)
VALUES (@demo_factura_pagada, @demo_hoy, 'TRANSFERENCIA', 250000.00, 0.00);
SET @demo_pago = LAST_INSERT_ID();

-- Incidente abierto: listo para mostrar ABIERTO -> EN_PROCESO por PATCH en S03.
INSERT INTO incidentes
    (contrato_id, titulo, descripcion, categoria, fecha_alta, prioridad, estado, version)
VALUES (@demo_contrato, 'DEMO - Humedad en living', 'Mancha de humedad junto al zocalo',
    'GENERAL', @demo_alta, 'MEDIA', 'ABIERTO', 0);
SET @demo_incidente_abierto = LAST_INSERT_ID();

INSERT INTO historial_estados_incidente (incidente_id, estado_anterior, estado_nuevo, fecha_hora)
VALUES (@demo_incidente_abierto, NULL, 'ABIERTO', @demo_alta);

-- Incidente en proceso: listo para registrar un informe con POST en S04.
INSERT INTO incidentes
    (contrato_id, titulo, descripcion, categoria, fecha_alta, prioridad, estado, version)
VALUES (@demo_contrato, 'DEMO - Perdida en cocina', 'Goteo debajo de la bacha',
    'PLOMERIA', @demo_alta, 'ALTA', 'EN_PROCESO', 0);
SET @demo_incidente_proceso = LAST_INSERT_ID();

INSERT INTO historial_estados_incidente (incidente_id, estado_anterior, estado_nuevo, fecha_hora)
VALUES (@demo_incidente_proceso, NULL, 'ABIERTO', @demo_alta),
       (@demo_incidente_proceso, 'ABIERTO', 'EN_PROCESO', @demo_proceso);

-- Incidente resuelto: tiene su informe y el historial completo, no solo el estado final.
INSERT INTO incidentes
    (contrato_id, titulo, descripcion, categoria, fecha_alta, prioridad, estado, version)
VALUES (@demo_contrato, 'DEMO - Canilla reparada', 'Se reparo una canilla que goteaba',
    'PLOMERIA', @demo_alta, 'BAJA', 'RESUELTO', 0);
SET @demo_incidente_resuelto = LAST_INSERT_ID();

INSERT INTO historial_estados_incidente (incidente_id, estado_anterior, estado_nuevo, fecha_hora)
VALUES (@demo_incidente_resuelto, NULL, 'ABIERTO', @demo_alta),
       (@demo_incidente_resuelto, 'ABIERTO', 'EN_PROCESO', @demo_proceso),
       (@demo_incidente_resuelto, 'EN_PROCESO', 'RESUELTO', @demo_resolucion);

INSERT INTO informes_resolucion
    (incidente_id, trabajo_realizado, fecha_resolucion, costo, observaciones, responsable)
VALUES (@demo_incidente_resuelto, 'Cambio de cuerito y prueba sin perdidas',
    @demo_resolucion, 4500.00, 'Informe precargado para consultas de la demo', 'Tecnico Demo');
SET @demo_informe = LAST_INSERT_ID();

INSERT INTO incidentes
    (contrato_id, titulo, descripcion, categoria, fecha_alta, prioridad, estado, version)
VALUES (@demo_contrato, 'DEMO - Reclamo cancelado', 'Reclamo duplicado de mantenimiento',
    'ELECTRICIDAD', @demo_alta, 'MEDIA', 'CANCELADO', 0);
SET @demo_incidente_cancelado = LAST_INSERT_ID();

INSERT INTO historial_estados_incidente (incidente_id, estado_anterior, estado_nuevo, fecha_hora)
VALUES (@demo_incidente_cancelado, NULL, 'ABIERTO', @demo_alta),
       (@demo_incidente_cancelado, 'ABIERTO', 'CANCELADO', @demo_proceso);

COMMIT;

-- RESULTADO 1: guardar estos IDs para la demo. Cada ejecucion muestra otros nuevos.
SELECT @demo_hoy AS fecha_demo, @demo_contrato AS contrato_activo,
    @demo_contrato_finalizado AS contrato_finalizado,
    @demo_factura_pendiente AS factura_para_pagar,
    @demo_factura_vencida AS factura_con_interes,
    @demo_factura_anulada AS factura_anulada,
    @demo_factura_pagada AS factura_ya_pagada, @demo_pago AS pago_precargado,
    @demo_incidente_abierto AS incidente_abierto,
    @demo_incidente_proceso AS incidente_para_resolver,
    @demo_incidente_resuelto AS incidente_resuelto,
    @demo_incidente_cancelado AS incidente_cancelado, @demo_informe AS informe_precargado;

-- RESULTADO 2: copiar el JSON de la fila deseada en Postman o Swagger.
-- S01 usa vencimiento explicito futuro: evita que la emision de hoy sea posterior al dia 10.
SELECT 'S01 emitir mensual' AS accion, 'POST /facturas' AS endpoint,
    JSON_OBJECT('contratoId', @demo_contrato, 'periodo', @demo_periodo,
        'concepto', 'DEMO - Alquiler mensual', 'fechaEmision', @demo_hoy,
        'fechaVencimiento', DATE_ADD(@demo_hoy, INTERVAL 10 DAY)) AS json_entrada,
    '201; repetir la mensual devuelve 409' AS resultado
UNION ALL
SELECT 'S02 pagar completa', 'POST /pagos',
    JSON_OBJECT('facturaId', @demo_factura_pendiente, 'medioPago', 'TRANSFERENCIA',
        'importePagado', 250000, 'interes', 0), '201; factura PAGADA; repetir devuelve 409'
UNION ALL
SELECT 'S02 pagar con interes', 'POST /pagos',
    JSON_OBJECT('facturaId', @demo_factura_vencida, 'medioPago', 'TRANSFERENCIA',
        'importePagado', 255000, 'interes', 5000), '201; conserva importe base 250000'
UNION ALL
SELECT 'S03 registrar incidente', 'POST /incidentes',
    JSON_OBJECT('contratoId', @demo_contrato, 'titulo', 'DEMO - Nuevo reclamo',
        'descripcion', 'Revisar enchufe de cocina', 'categoria', 'ELECTRICIDAD', 'prioridad', 'MEDIA'),
    '201; ABIERTO con historial inicial'
UNION ALL
SELECT 'S03 iniciar atencion', CONCAT('PATCH /incidentes/', @demo_incidente_abierto, '/estado'),
    JSON_OBJECT('estado', 'EN_PROCESO'), '200; agrega transicion al historial'
UNION ALL
SELECT 'S04 registrar informe', 'POST /informes-resolucion',
    JSON_OBJECT('incidenteId', @demo_incidente_proceso,
        'trabajoRealizado', 'Cambio de flexible y prueba hidraulica',
        'costo', 18500, 'observaciones', 'Sin perdidas', 'responsable', 'Tecnico Demo'),
    '201; incidente RESUELTO e historial actualizado; repetir devuelve 409';

-- RESULTADO 3: consultas listas para usar (sin cuerpo JSON).
SELECT CONCAT('GET /facturas?contratoId=', @demo_contrato) AS endpoint
UNION ALL SELECT CONCAT('GET /pagos/', @demo_pago)
UNION ALL SELECT CONCAT('GET /pagos?facturaId=', @demo_factura_pagada)
UNION ALL SELECT CONCAT('GET /incidentes?contratoId=', @demo_contrato)
UNION ALL SELECT CONCAT('GET /incidentes/', @demo_incidente_resuelto, '/historial')
UNION ALL SELECT CONCAT('GET /informes-resolucion/', @demo_informe);

-- Errores para mostrar: interes=-1 -> 400; factura anulada -> 409;
-- resolver incidente ABIERTO o CANCELADO -> 409. Para 404 usar un ID verificado inexistente.
-- Los estados cambian durante la demo. Reejecutar este archivo crea otra tanda fresca,
-- pero no reinicia la anterior. Los listados sin filtros incluiran todas las tandas.
