package com.rummy.gameservice.config;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shared feature flags controlling whether optional lobby sections (Tournaments and Private Rooms)
 * are visible to players and accepting new entries. Stored in MongoDB {@code platform_settings}
 * (doc {@code _id = "lobby_features"}) with a short local cache so all cluster pods converge within
 * a couple of seconds while handling explicit admin updates immediately.
 */
@Service
public class LobbyFeatureService {

    private static final Logger log = LoggerFactory.getLogger(LobbyFeatureService.class);
    static final String COLLECTION = "platform_settings";
    static final String DOC_ID = "lobby_features";
    private static final long CACHE_TTL_MS = 2_000L;

    public record LobbyFeatures(
            boolean tournamentsEnabled,
            boolean privateRoomsEnabled,
            String updatedAt,
            String updatedBy
    ) {
        public Map<String, Object> toMap() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("tournamentsEnabled", tournamentsEnabled);
            out.put("privateRoomsEnabled", privateRoomsEnabled);
            if (updatedAt != null) out.put("updatedAt", updatedAt);
            if (updatedBy != null) out.put("updatedBy", updatedBy);
            return out;
        }
    }

    private final MongoTemplate mongoTemplate;
    private volatile LobbyFeatures cached = new LobbyFeatures(true, true, null, null);
    private volatile long lastLoadedAtMs = 0L;

    public LobbyFeatureService() {
        this(null);
    }

    @Autowired
    public LobbyFeatureService(@Autowired(required = false) MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public LobbyFeatures getFeatures() {
        long now = System.currentTimeMillis();
        if (mongoTemplate == null) {
            return cached;
        }
        if (now - lastLoadedAtMs < CACHE_TTL_MS) {
            return cached;
        }
        return reloadFromDb();
    }

    public boolean isTournamentsEnabled() {
        return getFeatures().tournamentsEnabled();
    }

    public boolean isPrivateRoomsEnabled() {
        return getFeatures().privateRoomsEnabled();
    }

    public synchronized LobbyFeatures updateFeatures(
            Boolean tournamentsEnabled,
            Boolean privateRoomsEnabled,
            String updatedBy
    ) {
        LobbyFeatures current = getFeatures();
        boolean nextTournaments = tournamentsEnabled != null ? tournamentsEnabled : current.tournamentsEnabled();
        boolean nextPrivateRooms = privateRoomsEnabled != null ? privateRoomsEnabled : current.privateRoomsEnabled();
        String nowIso = Instant.now().toString();
        String actor = updatedBy != null && !updatedBy.isBlank() ? updatedBy : "admin";

        if (mongoTemplate != null) {
            try {
                Query query = new Query(Criteria.where("_id").is(DOC_ID));
                Update update = new Update()
                        .set("tournamentsEnabled", nextTournaments)
                        .set("privateRoomsEnabled", nextPrivateRooms)
                        .set("updatedAt", nowIso)
                        .set("updatedBy", actor);
                mongoTemplate.upsert(query, update, COLLECTION);
            } catch (Exception e) {
                log.warn("[LobbyFeatures] Failed to persist lobby features to MongoDB: {}", e.getMessage());
            }
        }

        LobbyFeatures updated = new LobbyFeatures(nextTournaments, nextPrivateRooms, nowIso, actor);
        this.cached = updated;
        this.lastLoadedAtMs = System.currentTimeMillis();
        log.info("[LobbyFeatures] Updated: tournamentsEnabled={}, privateRoomsEnabled={}, by={}",
                nextTournaments, nextPrivateRooms, actor);
        return updated;
    }

    private synchronized LobbyFeatures reloadFromDb() {
        long now = System.currentTimeMillis();
        if (now - lastLoadedAtMs < CACHE_TTL_MS) {
            return cached;
        }
        try {
            Document doc = mongoTemplate.findOne(new Query(Criteria.where("_id").is(DOC_ID)), Document.class, COLLECTION);
            if (doc != null) {
                boolean trn = !Boolean.FALSE.equals(doc.get("tournamentsEnabled"));
                boolean prv = !Boolean.FALSE.equals(doc.get("privateRoomsEnabled"));
                Object rawUpdatedAt = doc.get("updatedAt");
                String updatedAt = rawUpdatedAt != null ? String.valueOf(rawUpdatedAt) : null;
                Object rawUpdatedBy = doc.get("updatedBy");
                String updatedBy = rawUpdatedBy != null ? String.valueOf(rawUpdatedBy) : null;
                cached = new LobbyFeatures(trn, prv, updatedAt, updatedBy);
            }
        } catch (Exception e) {
            log.warn("[LobbyFeatures] Could not load lobby features from MongoDB (using cached): {}", e.getMessage());
        }
        lastLoadedAtMs = now;
        return cached;
    }
}
