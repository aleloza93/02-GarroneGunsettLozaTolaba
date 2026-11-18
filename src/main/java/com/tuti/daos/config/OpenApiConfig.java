package com.tuti.daos.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.context.annotation.Configuration;

// Esto arma la portada de Swagger; no cambia las reglas de nuestros servicios.
@Configuration
@OpenAPIDefinition(info = @Info(
        title = "HogarYA - TP02 DAOS",
        version = "1.0",
        description = """
                API del equipo Garrone, Gunsett, Loza y Tolaba.
                Disponibles Facturas, Pagos, Informes de resolucion y consulta de Contratos.
                Try it out ejecuta operaciones reales: un POST valido guarda el pago.
                No se admiten pagos parciales ni mas de un pago por factura.
                Los enlaces permiten navegar entre facturas, contratos y pagos.
                """))
public class OpenApiConfig {}
