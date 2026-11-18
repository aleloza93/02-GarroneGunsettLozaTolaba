
package com.tuti.daos.service.impl;

import java.time.LocalDate;
import java.time.Clock;
import java.time.format.DateTimeParseException;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.tuti.daos.common.exception.DatosInvalidosException;
import com.tuti.daos.common.exception.RecursoNoEncontradoException;

import com.tuti.daos.common.exception.ConflictoNegocioException;
import com.tuti.daos.dto.FacturaRequest;
import com.tuti.daos.dto.FacturaResponse;
import com.tuti.daos.dto.PagoResponse;
import com.tuti.daos.entities.Contrato;
import com.tuti.daos.entities.Factura;
import com.tuti.daos.repository.FacturaRepository;
import com.tuti.daos.service.ContratoService;
import com.tuti.daos.service.FacturaService;
import com.tuti.daos.service.PagoService;
import com.tuti.daos.utilidades.EstadoContrato;
import com.tuti.daos.utilidades.EstadoFactura;

@Service
public class FacturaServiceImpl implements FacturaService {

    private final FacturaRepository facturaRepository;
    private final ContratoService contratoService;
    private final PagoService pagoService;
    private final Clock clock;

    public FacturaServiceImpl(FacturaRepository facturaRepository,
                              ContratoService contratoService,
                              PagoService pagoService, Clock clock) {
        this.facturaRepository = facturaRepository;
        this.contratoService = contratoService;
        this.pagoService = pagoService;
        this.clock = clock;
    }

    @Override
    @Transactional
    public FacturaResponse emitir(FacturaRequest req) {
        // El bloqueo del contrato evita emitir dos mensuales iguales al mismo tiempo.
        Contrato contrato = contratoService.obtenerParaFacturar(req.getContratoId());

        if (contrato.isEliminado() || contrato.getEstado() != EstadoContrato.ACTIVO) {
            throw new ConflictoNegocioException("El contrato debe estar activo");
        }

        YearMonth periodo = validarPeriodo(req.getPeriodo());
        LocalDate finContrato = contrato.getFechaInicio()
                .plusMonths(contrato.getDuracionMeses()).minusDays(1);
        if (periodo.atDay(1).isAfter(finContrato)
                || periodo.atEndOfMonth().isBefore(contrato.getFechaInicio())) {
            throw new DatosInvalidosException(
                    "El período no tiene ningún día dentro de la vigencia del contrato");
        }

        boolean mensual = req.getImporte() == null;
        if (mensual && facturaRepository.existsByContratoIdAndPeriodoAndMensualTrueAndEstadoNot(
                req.getContratoId(), req.getPeriodo(), EstadoFactura.ANULADA)) {
            throw new ConflictoNegocioException(
                    "Ya existe una facturación mensual no anulada para ese contrato y período");
        }

        LocalDate vencimiento = req.getFechaVencimiento() != null
                ? req.getFechaVencimiento()
                : periodo.atDay(Math.min(contrato.getDiaVencimiento(), periodo.lengthOfMonth()));
        LocalDate emision = req.getFechaEmision() != null ? req.getFechaEmision() : LocalDate.now(clock);
        if (emision.isAfter(vencimiento)) {
            throw new DatosInvalidosException(
                    "La fecha de emisión no puede ser posterior al vencimiento");
        }

        Factura factura = new Factura();
        factura.setContrato(contrato);
        factura.setPeriodo(req.getPeriodo());
        factura.setConcepto(req.getConcepto());
        factura.setFechaEmision(emision);
        factura.setFechaVencimiento(vencimiento);
        factura.setImporte(mensual ? contrato.getImporteMensual() : req.getImporte());
        factura.setEstado(EstadoFactura.PENDIENTE);
        factura.setMensual(mensual);

        return toResponse(facturaRepository.save(factura));
    }

    @Override
    @Transactional(readOnly = true)
    public FacturaResponse obtener(Long id) {
        return toResponse(buscarOFallar(id));
    }

    @Override
    @Transactional(readOnly = true)
    public List<FacturaResponse> listar(Long contratoId, String periodo, EstadoFactura estado) {
        if (contratoId != null) validarId(contratoId);
        if (periodo != null) validarPeriodo(periodo);
        EstadoFactura estadoBd = estado;
        Boolean vencidas = null;
        if (estado == EstadoFactura.PENDIENTE) {
            vencidas = false;
        } else if (estado == EstadoFactura.VENCIDA) {
            estadoBd = EstadoFactura.PENDIENTE;
            vencidas = true;
        }
        return facturaRepository.buscar(contratoId, periodo, estadoBd, vencidas, LocalDate.now(clock))
                .stream().map(this::toResponse).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public FacturaResponse anular(Long id) {
        validarId(id);
        // Pagar y anular bloquean la misma fila hasta terminar su transaccion.
        Factura factura = facturaRepository.buscarParaActualizar(id).orElseThrow(() ->
                new RecursoNoEncontradoException("La factura " + id + " no existe"));
        EstadoFactura actual = estadoEfectivo(factura);
        if (actual != EstadoFactura.PENDIENTE && actual != EstadoFactura.VENCIDA) {
            throw new ConflictoNegocioException(
                    "Solo se pueden anular facturas pendientes o vencidas (estado actual: " + actual + ")");
        }
        factura.setEstado(EstadoFactura.ANULADA);
        return toResponse(facturaRepository.save(factura));
    }

    private Factura buscarOFallar(Long id) {
        validarId(id);
        return facturaRepository.findById(id).orElseThrow(() ->
                new RecursoNoEncontradoException("La factura " + id + " no existe"));
    }

    private EstadoFactura estadoEfectivo(Factura f) {
        if (f.getEstado() == EstadoFactura.PENDIENTE && LocalDate.now(clock).isAfter(f.getFechaVencimiento())) {
            return EstadoFactura.VENCIDA;
        }
        return f.getEstado();
    }

    private FacturaResponse toResponse(Factura f) {
        EstadoFactura estado = estadoEfectivo(f);
        Long pagoId = null;
        if (estado == EstadoFactura.PAGADA) {
            List<PagoResponse> pagos = pagoService.buscarIdPorFactura(f.getId());
            if (!pagos.isEmpty()) {
                pagoId = pagos.get(0).id();
            }
        }
        return new FacturaResponse(f.getId(), f.getContrato().getId(), f.getPeriodo(), f.getConcepto(),
                f.getFechaEmision(), f.getFechaVencimiento(), f.getImporte(), estado, f.isMensual(), pagoId);
    }
    
    private void validarId(Long id) {
        if (id == null || id <= 0) {
            throw new DatosInvalidosException("El identificador debe ser positivo.");
        }
    }

    private YearMonth validarPeriodo(String periodo) {
        try {
            if (periodo == null || !periodo.matches("\\d{4}-(0[1-9]|1[0-2])")) {
                throw new DatosInvalidosException("El periodo debe tener formato AAAA-MM.");
            }
            return YearMonth.parse(periodo);
        } catch (DateTimeParseException e) {
            throw new DatosInvalidosException("El periodo debe tener formato AAAA-MM.");
        }
    }
}
