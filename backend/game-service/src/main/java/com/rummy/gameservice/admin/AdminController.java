package com.rummy.gameservice.admin;

import com.rummy.gameservice.config.LobbyFeatureService;
import com.rummy.gameservice.lifecycle.GracefulDrainLifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Objects;

/**
 * REST controller providing administrative oversight, diagnostics, and compliance reporting.
 * Requires the X-Admin-Key header (enforced by ApiAuthFilter).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminMetricsService adminMetricsService;
    private final GracefulDrainLifecycle drainLifecycle;
    private LobbyFeatureService lobbyFeatureService;

    public AdminController(AdminMetricsService adminMetricsService, GracefulDrainLifecycle drainLifecycle) {
        this.adminMetricsService = Objects.requireNonNull(adminMetricsService);
        this.drainLifecycle = Objects.requireNonNull(drainLifecycle);
    }

    @Autowired(required = false)
    public void setLobbyFeatureService(LobbyFeatureService lobbyFeatureService) {
        this.lobbyFeatureService = lobbyFeatureService;
    }

    @GetMapping("/diagnostics")
    public ResponseEntity<Map<String, Object>> getDiagnostics() {
        return ResponseEntity.ok(adminMetricsService.getSystemDiagnostics());
    }

    /**
     * Takes this node out of rotation (readiness down, no new tables) while live games finish.
     * Hits only the pod the request lands on; in Kubernetes prefer a rolling restart, which drains via SIGTERM.
     */
    @PostMapping("/drain")
    public ResponseEntity<Map<String, Object>> setDrainMode(@RequestParam(defaultValue = "true") boolean drain) {
        if (drain) {
            drainLifecycle.beginDrain("admin request");
        } else {
            drainLifecycle.cancelDrain();
        }
        Map<String, Object> diag = adminMetricsService.getSystemDiagnostics();
        return ResponseEntity.ok(Map.of(
                "success", true,
                "serverInstanceId", diag.get("serverInstanceId"),
                "isDraining", drain,
                "liveTables", diag.get("liveTables"),
                "message", drain ? "Node is draining: no new tables; live games will finish." : "Drain cancelled."
        ));
    }

    @GetMapping("/compliance/status")
    public ResponseEntity<Map<String, Object>> getComplianceStatus() {
        return ResponseEntity.ok(Map.of(
                "jurisdiction", "Operator-licensed markets only",
                "applicableAct", "Skill gaming; each operator holds the licence for its market",
                "operationalMode", "B2B real money (operator seamless wallet)",
                "realMoneyWageringEnabled", true,
                "currency", "INR",
                "status", "OPERATIONAL",
                "timestamp", java.time.Instant.now().toString()
        ));
    }

    @GetMapping("/lobby-features")
    public ResponseEntity<Map<String, Object>> getLobbyFeatures() {
        LobbyFeatureService.LobbyFeatures features = lobbyFeatureService != null
                ? lobbyFeatureService.getFeatures()
                : new LobbyFeatureService.LobbyFeatures(true, true, null, null);
        return ResponseEntity.ok(features.toMap());
    }

    @PutMapping("/lobby-features")
    public ResponseEntity<Map<String, Object>> updateLobbyFeatures(@RequestBody Map<String, Object> body) {
        Boolean trn = body.get("tournamentsEnabled") instanceof Boolean b ? b : null;
        Boolean prv = body.get("privateRoomsEnabled") instanceof Boolean b ? b : null;
        String updatedBy = body.get("updatedBy") != null ? String.valueOf(body.get("updatedBy")) : "admin";
        if (lobbyFeatureService == null) {
            return ResponseEntity.ok(new LobbyFeatureService.LobbyFeatures(
                    trn == null || trn,
                    prv == null || prv,
                    java.time.Instant.now().toString(),
                    updatedBy
            ).toMap());
        }
        return ResponseEntity.ok(lobbyFeatureService.updateFeatures(trn, prv, updatedBy).toMap());
    }
}
