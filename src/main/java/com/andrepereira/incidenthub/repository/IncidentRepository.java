package com.andrepereira.incidenthub.repository;

import com.andrepereira.incidenthub.domain.Incident;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident, UUID>, JpaSpecificationExecutor<Incident> {

    Optional<Incident> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Incident i where i.code = :code")
    Optional<Incident> findByCodeForUpdate(@Param("code") String code);

    boolean existsByCode(String code);

    @Query(value = "SELECT nextval('incident_code_seq')", nativeQuery = true)
    Long nextCodeSequence();
}
