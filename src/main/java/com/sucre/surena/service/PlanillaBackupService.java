package com.sucre.surena.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sucre.surena.entity.*;
import com.sucre.surena.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PlanillaBackupService {

    private final PlanillaBackupRepository backupRepository;
    private final PlanillaRepository planillaRepository;
    private final PlanillaDetalleConceptoRepository conceptoRepository;
    private final ConceptoRepository conceptRepository;
    private final ObjectMapper objectMapper;

    @PersistenceContext
    private EntityManager entityManager;

    private static final DateTimeFormatter NOMBRE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    @Transactional(readOnly = true)
    public List<PlanillaBackup> listar() {
        return backupRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional
    public PlanillaBackup crear(Long planillaId, String storage) {
        Planilla planilla = planillaRepository.findById(planillaId)
                .orElseThrow(() -> new IllegalArgumentException("Planilla no encontrada"));
        String modo = normalizarStorage(storage);
        String datos = snapshot(planilla);
        String ts = LocalDateTime.now().format(NOMBRE_TS);
        String nombre = String.format("Backup %s - %s", planilla.getNombre(), ts.replace('_', ' '));
        String archivoNombre = String.format("backup_planilla_%d_%s.json", planilla.getId(), ts);

        PlanillaBackup backup = PlanillaBackup.builder()
                .planillaId(planilla.getId())
                .nombre(nombre)
                .periodoAnio(planilla.getPeriodoAnio())
                .periodoMes(planilla.getPeriodoMes())
                .storage(modo)
                .datos(PlanillaBackup.STORAGE_DB.equals(modo) ? datos : null)
                .archivoNombre(archivoNombre)
                .build();
        backup = backupRepository.save(backup);
        // para externo devolvemos datos en memoria via campo transitorio? no; controller usará snapshot.
        if (PlanillaBackup.STORAGE_EXTERNO.equals(modo)) {
            backup.setDatos(datos);
        }
        return backup;
    }

    @Transactional(readOnly = true)
    public PlanillaBackup obtenerParaDescarga(Long backupId) {
        PlanillaBackup backup = backupRepository.findById(backupId)
                .orElseThrow(() -> new IllegalArgumentException("Backup no encontrado"));
        if (backup.getDatos() == null || backup.getDatos().isBlank()) {
            if (backup.getPlanillaId() != null) {
                planillaRepository.findById(backup.getPlanillaId()).ifPresent(p -> backup.setDatos(snapshot(p)));
            }
        }
        if (backup.getDatos() == null || backup.getDatos().isBlank()) {
            throw new IllegalArgumentException("El backup no tiene datos almacenados para descargar");
        }
        return backup;
    }

    @Transactional
    public PlanillaBackup importarExterno(String nombreArchivo, byte[] contenido) {
        String datos = new String(contenido, StandardCharsets.UTF_8);
        JsonNode root = leer(datos);
        Long planillaId = longNode(root, "planillaId");
        Integer anio = intNode(root, "periodoAnio");
        Integer mes = intNode(root, "periodoMes");
        String nombrePlanilla = textNode(root, "nombrePlanilla");
        String ts = LocalDateTime.now().format(NOMBRE_TS).replace('_', ' ');
        String nombre = "Backup importado " + (nombrePlanilla != null ? nombrePlanilla : "planilla") + " - " + ts;
        PlanillaBackup backup = PlanillaBackup.builder()
                .planillaId(planillaId)
                .nombre(nombre)
                .periodoAnio(anio)
                .periodoMes(mes)
                .storage(PlanillaBackup.STORAGE_EXTERNO)
                .datos(null)
                .archivoNombre(nombreArchivo != null && !nombreArchivo.isBlank() ? nombreArchivo : "backup_externo.json")
                .build();
        // Guardamos metadatos; el contenido se usa solo para restaurar al vuelo si se pide. No persistimos datos.
        backup = backupRepository.save(backup);
        backup.setDatos(datos);
        return backup;
    }

    @Transactional
    public Planilla restaurar(Long backupId, byte[] contenidoExterno) {
        PlanillaBackup backup = backupRepository.findById(backupId)
                .orElseThrow(() -> new IllegalArgumentException("Backup no encontrado"));
        String datos = backup.getDatos();
        if ((datos == null || datos.isBlank()) && contenidoExterno != null && contenidoExterno.length > 0) {
            datos = new String(contenidoExterno, StandardCharsets.UTF_8);
        }
        if (datos == null || datos.isBlank()) {
            throw new IllegalArgumentException("El backup no tiene datos. Si es externo, suba el archivo de backup para restaurar.");
        }
        JsonNode root = leer(datos);
        Long planillaId = longNode(root, "planillaId");
        if (planillaId == null) throw new IllegalArgumentException("El backup no contiene planillaId");

        Planilla planilla = planillaRepository.findById(planillaId)
                .orElseThrow(() -> new IllegalArgumentException("La planilla original no existe (id=" + planillaId + ")"));
        if (Planilla.ESTADO_CERRADA.equals(planilla.getEstado())) {
            throw new IllegalArgumentException("La planilla está cerrada: no se puede restaurar");
        }

        conceptoRepository.deleteByPlanillaId(planillaId);
        entityManager.flush();

        Map<Long, Concepto> conceptosPorId = new HashMap<>();
        Map<String, Concepto> conceptosPorCodigo = new HashMap<>();
        for (Concepto c : conceptRepository.findAll()) {
            if (c.getId() != null) conceptosPorId.put(c.getId(), c);
            if (c.getCodigo() != null) conceptosPorCodigo.put(c.getCodigo(), c);
        }

        JsonNode detalles = root.path("detalles");
        if (detalles.isArray()) {
            for (JsonNode d : detalles) {
                Long conceptoId = longNode(d, "conceptoId");
                String codigo = textNode(d, "conceptoCodigo");
                Concepto concepto = conceptoId != null ? conceptosPorId.get(conceptoId) : null;
                if (concepto == null && codigo != null) concepto = conceptosPorCodigo.get(codigo);
                if (concepto == null) continue;
                PlanillaDetalleConcepto pdc = PlanillaDetalleConcepto.builder()
                        .planillaDetalleId(longNode(d, "planillaDetalleId"))
                        .planillaId(planillaId)
                        .empleadoId(longNode(d, "empleadoId"))
                        .item(intNode(d, "item"))
                        .horasTrabajadas(decimalNode(d, "horasTrabajadas"))
                        .jornalHora(decimalNode(d, "jornalHora"))
                        .diasAntiguedad(intNode(d, "diasAntiguedad"))
                        .bonoAntigPct(decimalNode(d, "bonoAntigPct"))
                        .concepto(concepto)
                        .tipo(textNode(d, "tipo"))
                        .monto(decimalNode(d, "monto"))
                        .build();
                conceptoRepository.save(pdc);
            }
        }
        entityManager.flush();
        entityManager.clear();
        return planillaRepository.findById(planillaId).orElseThrow();
    }

    @Transactional
    public void eliminar(Long backupId) {
        if (!backupRepository.existsById(backupId)) {
            throw new IllegalArgumentException("Backup no encontrado");
        }
        backupRepository.deleteById(backupId);
    }

    private String snapshot(Planilla planilla) {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("version", 1);
            root.put("planillaId", planilla.getId());
            root.put("nombrePlanilla", planilla.getNombre());
            root.put("periodoAnio", planilla.getPeriodoAnio());
            root.put("periodoMes", planilla.getPeriodoMes());
            root.put("estado", planilla.getEstado());
            root.put("fechaLiquidacion", planilla.getFechaLiquidacion() != null ? planilla.getFechaLiquidacion().toString() : null);
            root.put("createdAt", LocalDateTime.now().toString());
            ArrayNode detalles = root.putArray("detalles");
            List<PlanillaDetalleConcepto> filas = conceptoRepository.findByPlanillaDetalleIdInOrderByIdAsc(
                    detalleIdsDePlanilla(planilla.getId()));
            // fallback: query by planillaId through all concepts
            if (filas.isEmpty()) {
                filas = conceptoRepository.findAll().stream()
                        .filter(c -> Objects.equals(c.getPlanillaId(), planilla.getId()))
                        .sorted(Comparator.comparing(PlanillaDetalleConcepto::getId))
                        .toList();
            }
            for (PlanillaDetalleConcepto c : filas) {
                ObjectNode n = detalles.addObject();
                n.put("planillaDetalleId", c.getPlanillaDetalleId());
                n.put("planillaId", c.getPlanillaId());
                n.put("empleadoId", c.getEmpleadoId());
                n.put("item", c.getItem());
                putDecimal(n, "horasTrabajadas", c.getHorasTrabajadas());
                putDecimal(n, "jornalHora", c.getJornalHora());
                n.put("diasAntiguedad", c.getDiasAntiguedad());
                putDecimal(n, "bonoAntigPct", c.getBonoAntigPct());
                n.put("conceptoId", c.getConcepto() != null ? c.getConcepto().getId() : null);
                n.put("conceptoCodigo", c.getConcepto() != null ? c.getConcepto().getCodigo() : null);
                n.put("tipo", c.getTipo());
                putDecimal(n, "monto", c.getMonto());
            }
            return objectMapper.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo generar el backup: " + e.getMessage(), e);
        }
    }

    private List<Long> detalleIdsDePlanilla(Long planillaId) {
        @SuppressWarnings("unchecked")
        List<Number> ids = entityManager.createNativeQuery(
                        "SELECT DISTINCT planilla_detalle_id FROM planilla_detalle_concepto WHERE planilla_id = :pid")
                .setParameter("pid", planillaId)
                .getResultList();
        List<Long> res = new ArrayList<>();
        for (Number n : ids) if (n != null) res.add(n.longValue());
        return res;
    }

    private String normalizarStorage(String storage) {
        if (storage == null) return PlanillaBackup.STORAGE_DB;
        String s = storage.trim().toUpperCase();
        if (PlanillaBackup.STORAGE_EXTERNO.equals(s)) return PlanillaBackup.STORAGE_EXTERNO;
        return PlanillaBackup.STORAGE_DB;
    }

    private JsonNode leer(String datos) {
        try {
            return objectMapper.readTree(datos);
        } catch (Exception e) {
            throw new IllegalArgumentException("Archivo de backup inválido: " + e.getMessage());
        }
    }

    private Long longNode(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asLong();
    }

    private Integer intNode(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asInt();
    }

    private String textNode(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private BigDecimal decimalNode(JsonNode n, String field) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) return BigDecimal.ZERO;
        try { return new BigDecimal(v.asText()); } catch (Exception e) { return BigDecimal.ZERO; }
    }

    private void putDecimal(ObjectNode n, String field, BigDecimal v) {
        n.put(field, v == null ? "0" : v.toPlainString());
    }
}
