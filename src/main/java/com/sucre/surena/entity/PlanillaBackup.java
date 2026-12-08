package com.sucre.surena.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "planilla_backup")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlanillaBackup {

    public static final String STORAGE_DB = "DB";
    public static final String STORAGE_EXTERNO = "EXTERNO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "planilla_id")
    private Long planillaId;

    @Column(nullable = false, length = 200)
    private String nombre;

    @Column(name = "periodo_anio")
    private Integer periodoAnio;

    @Column(name = "periodo_mes")
    private Integer periodoMes;

    @Column(nullable = false, length = 20)
    private String storage;

    @Column(columnDefinition = "TEXT")
    private String datos;

    @Column(name = "archivo_nombre", length = 255)
    private String archivoNombre;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
