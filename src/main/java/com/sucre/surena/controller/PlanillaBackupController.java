package com.sucre.surena.controller;

import com.sucre.surena.entity.PlanillaBackup;
import com.sucre.surena.service.PlanillaBackupService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/personal/planillas/backups")
@RequiredArgsConstructor
public class PlanillaBackupController {

    private final PlanillaBackupService backupService;

    @GetMapping
    public List<Map<String, Object>> listar() {
        return backupService.listar().stream().map(this::toDto).toList();
    }

    @PostMapping
    public ResponseEntity<?> crear(@RequestParam Long planillaId,
                                   @RequestParam(defaultValue = "DB") String storage) {
        try {
            PlanillaBackup backup = backupService.crear(planillaId, storage);
            if (PlanillaBackup.STORAGE_EXTERNO.equals(backup.getStorage())) {
                byte[] bytes = backup.getDatos() != null ? backup.getDatos().getBytes(StandardCharsets.UTF_8) : new byte[0];
                return ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + backup.getArchivoNombre() + "\"")
                        .header("X-Backup-Nombre", backup.getNombre())
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .contentLength(bytes.length)
                        .body(bytes);
            }
            return ResponseEntity.ok(toDto(backup));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(error("No se pudo crear el backup: " + e.getMessage()));
        }
    }

    @GetMapping("/{id}/descargar")
    public ResponseEntity<?> descargar(@PathVariable Long id) {
        try {
            PlanillaBackup backup = backupService.obtenerParaDescarga(id);
            byte[] bytes = backup.getDatos().getBytes(StandardCharsets.UTF_8);
            String nombre = backup.getArchivoNombre() != null ? backup.getArchivoNombre() : ("backup_" + id + ".json");
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nombre + "\"")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(bytes.length)
                    .body(bytes);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        }
    }

    @PostMapping("/{id}/restaurar")
    public ResponseEntity<?> restaurar(@PathVariable Long id,
                                       @RequestParam(required = false) MultipartFile archivo) {
        try {
            byte[] contenido = (archivo != null && !archivo.isEmpty()) ? archivo.getBytes() : null;
            var planilla = backupService.restaurar(id, contenido);
            return ResponseEntity.ok(Map.of("mensaje", "Planilla restaurada", "planillaId", planilla.getId()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(error("No se pudo restaurar: " + e.getMessage()));
        }
    }

    @PostMapping("/importar")
    public ResponseEntity<?> importar(@RequestParam("archivo") MultipartFile archivo) {
        try {
            PlanillaBackup backup = backupService.importarExterno(archivo.getOriginalFilename(), archivo.getBytes());
            return ResponseEntity.ok(toDto(backup));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(error("No se pudo importar: " + e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> eliminar(@PathVariable Long id) {
        try {
            backupService.eliminar(id);
            return ResponseEntity.ok(Map.of("mensaje", "Backup eliminado"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(error(e.getMessage()));
        }
    }

    private Map<String, Object> toDto(PlanillaBackup b) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", b.getId());
        m.put("planillaId", b.getPlanillaId());
        m.put("nombre", b.getNombre());
        m.put("periodoAnio", b.getPeriodoAnio());
        m.put("periodoMes", b.getPeriodoMes());
        m.put("storage", b.getStorage());
        m.put("archivoNombre", b.getArchivoNombre());
        m.put("createdAt", b.getCreatedAt());
        m.put("tieneDatos", b.getDatos() != null && !b.getDatos().isBlank());
        return m;
    }

    private Map<String, String> error(String mensaje) {
        Map<String, String> body = new HashMap<>();
        body.put("error", mensaje);
        return body;
    }
}
