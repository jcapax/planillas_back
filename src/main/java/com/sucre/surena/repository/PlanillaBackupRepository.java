package com.sucre.surena.repository;

import com.sucre.surena.entity.PlanillaBackup;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PlanillaBackupRepository extends JpaRepository<PlanillaBackup, Long> {
    List<PlanillaBackup> findAllByOrderByCreatedAtDesc();
}
