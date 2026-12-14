package com.rummy.gameservice.config;

import com.rummy.gameservice.admin.AdminController;
import com.rummy.gameservice.admin.AdminMetricsService;
import com.rummy.gameservice.lifecycle.GracefulDrainLifecycle;
import com.rummy.gameservice.privateroom.PrivateRoomController;
import com.rummy.gameservice.privateroom.PrivateRoomService;
import com.rummy.gameservice.security.AuthController;
import com.rummy.gameservice.security.AuthenticatedPlayer;
import com.rummy.gameservice.security.JwtService;
import com.rummy.gameservice.tournament.TournamentController;
import com.rummy.gameservice.tournament.TournamentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LobbyFeatureToggleTest {

    private LobbyFeatureService featureService;
    private AuthController authController;
    private AdminController adminController;
    private TournamentService tournamentService;
    private TournamentController tournamentController;
    private PrivateRoomService privateRoomService;
    private PrivateRoomController privateRoomController;

    @BeforeEach
    void setUp() {
        featureService = new LobbyFeatureService();
        JwtService jwtService = new JwtService("SecretSigningKeyForTestingPurposesMustBeAtLeast32BytesLong!", 1);
        authController = new AuthController(jwtService, 12, false);
        authController.setLobbyFeatureService(featureService);

        adminController = new AdminController(mock(AdminMetricsService.class), mock(GracefulDrainLifecycle.class));
        adminController.setLobbyFeatureService(featureService);

        tournamentService = mock(TournamentService.class);
        tournamentController = new TournamentController(tournamentService);
        tournamentController.setLobbyFeatureService(featureService);

        privateRoomService = mock(PrivateRoomService.class);
        privateRoomController = new PrivateRoomController(privateRoomService);
        privateRoomController.setLobbyFeatureService(featureService);
    }

    @Test
    @DisplayName("Public auth config reflects default enabled state and live admin updates")
    void authConfigReflectsAdminFeatureToggles() {
        Map<String, Object> initial = authController.publicConfig().getBody();
        assertThat(initial).containsEntry("tournamentsEnabled", true).containsEntry("privateRoomsEnabled", true);

        adminController.updateLobbyFeatures(Map.of("tournamentsEnabled", false, "updatedBy", "superadmin"));
        Map<String, Object> afterDisableTrn = authController.publicConfig().getBody();
        assertThat(afterDisableTrn).containsEntry("tournamentsEnabled", false).containsEntry("privateRoomsEnabled", true);

        adminController.updateLobbyFeatures(Map.of("privateRoomsEnabled", false, "updatedBy", "superadmin"));
        Map<String, Object> afterDisableBoth = authController.publicConfig().getBody();
        assertThat(afterDisableBoth).containsEntry("tournamentsEnabled", false).containsEntry("privateRoomsEnabled", false);

        adminController.updateLobbyFeatures(Map.of("tournamentsEnabled", true, "privateRoomsEnabled", true));
        Map<String, Object> afterReEnable = authController.publicConfig().getBody();
        assertThat(afterReEnable).containsEntry("tournamentsEnabled", true).containsEntry("privateRoomsEnabled", true);
    }

    @Test
    @DisplayName("Disabled tournaments hide public list and block registration with 403 FEATURE_DISABLED")
    void disabledTournamentsHideListAndBlockRegister() {
        when(tournamentService.listPublicTournaments("P1", null)).thenReturn(List.of(Map.of("tournamentId", "TRN_1")));
        MockHttpServletRequest req = playerRequest("P1");

        assertThat(tournamentController.listTournaments(req, "P1", null).getBody())
                .extracting(m -> m.get("tournaments"))
                .isEqualTo(List.of(Map.of("tournamentId", "TRN_1")));

        featureService.updateFeatures(false, true, "admin");

        Map<String, Object> hiddenList = tournamentController.listTournaments(req, "P1", null).getBody();
        assertThat(hiddenList).containsEntry("disabled", true).containsEntry("tournaments", List.of());

        ResponseEntity<?> regRes = tournamentController.register(req, "TRN_1", Map.of("playerId", "P1"));
        assertThat(regRes.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat((Map<?, ?>) regRes.getBody()).extracting(m -> m.get("error")).isEqualTo("FEATURE_DISABLED");
    }

    @Test
    @DisplayName("Disabled private rooms block room create and join with 403 FEATURE_DISABLED")
    void disabledPrivateRoomsBlockCreateAndJoin() {
        MockHttpServletRequest req = playerRequest("P1");
        when(privateRoomService.createRoom("P1", "P1", "POINTS_13", 2, 80))
                .thenReturn(Map.of("success", true));

        assertThat(privateRoomController.create(req, Map.of("rulesetId", "POINTS_13", "maxPlayers", 2, "stakeTier", 80))
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        featureService.updateFeatures(true, false, "admin");

        PrivateRoomService freshService = mock(PrivateRoomService.class);
        PrivateRoomController guarded = new PrivateRoomController(freshService);
        guarded.setLobbyFeatureService(featureService);

        ResponseEntity<?> createRes = guarded.create(req, Map.of("rulesetId", "POINTS_13", "maxPlayers", 2, "stakeTier", 80));
        assertThat(createRes.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat((Map<?, ?>) createRes.getBody()).extracting(m -> m.get("error")).isEqualTo("FEATURE_DISABLED");

        ResponseEntity<?> joinRes = guarded.join(req, "ABC123", Map.of("playerId", "P1"));
        assertThat(joinRes.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat((Map<?, ?>) joinRes.getBody()).extracting(m -> m.get("error")).isEqualTo("FEATURE_DISABLED");

        verifyNoInteractions(freshService);
        assertThat(adminController.getLobbyFeatures().getBody())
                .containsEntry("tournamentsEnabled", true)
                .containsEntry("privateRoomsEnabled", false);
    }

    private static MockHttpServletRequest playerRequest(String playerId) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setAttribute(AuthenticatedPlayer.REQUEST_ATTRIBUTE, playerId);
        return req;
    }
}
