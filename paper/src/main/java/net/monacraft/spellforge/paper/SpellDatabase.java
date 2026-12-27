package net.monacraft.spellforge.paper;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import net.monacraft.spellforge.model.SpellModel.CircuitNode;
import net.monacraft.spellforge.model.SpellModel.FragmentInstance;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.*;

final class SpellDatabase implements AutoCloseable {
    private final Connection connection;
    private final Gson gson = new GsonBuilder()
            .registerTypeAdapter(Instant.class, (com.google.gson.JsonSerializer<Instant>) (value, type, context) -> new com.google.gson.JsonPrimitive(value.toEpochMilli()))
            .registerTypeAdapter(Instant.class, (com.google.gson.JsonDeserializer<Instant>) (json, type, context) -> Instant.ofEpochMilli(json.getAsLong()))
            .create();

    SpellDatabase(Path path) throws Exception {
        Files.createDirectories(path.getParent());
        connection = DriverManager.getConnection("jdbc:sqlite:" + path.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=FULL");
            statement.execute("PRAGMA foreign_keys=ON");
            statement.execute("PRAGMA busy_timeout=5000");
        }
        migrate();
        backfillEmbeddedFragments();
    }

    private final Map<String,UUID> gearOwners=new HashMap<>();
    synchronized boolean ownsEquipment(String instance,UUID owner){UUID.fromString(instance);UUID known=gearOwners.get(instance);if(known!=null)return known.equals(owner);try(var add=connection.prepareStatement("INSERT OR IGNORE INTO magic_equipment_owners(instance_uuid,owner_uuid) VALUES(?,?)")){add.setString(1,instance);add.setString(2,owner.toString());add.executeUpdate();try(var q=connection.prepareStatement("SELECT owner_uuid FROM magic_equipment_owners WHERE instance_uuid=?")){q.setString(1,instance);try(var row=q.executeQuery()){if(!row.next())throw new IllegalStateException("Equipment ledger missing");UUID actual=UUID.fromString(row.getString(1));if(gearOwners.size()>=2048)gearOwners.clear();gearOwners.put(instance,actual);return owner.equals(actual);}}}catch(SQLException error){throw new IllegalStateException(error);}}
    synchronized boolean transferEquipment(String instance,UUID from,UUID to){if(from.equals(to)||!ownsEquipment(instance,from))return false;try{connection.setAutoCommit(false);try{try(var update=connection.prepareStatement("UPDATE magic_equipment_owners SET owner_uuid=? WHERE instance_uuid=? AND owner_uuid=?")){update.setString(1,to.toString());update.setString(2,instance);update.setString(3,from.toString());if(update.executeUpdate()!=1){connection.rollback();return false;}}try(var values=connection.prepareStatement("UPDATE magic_equipment_runtime SET owner_uuid=? WHERE instance_uuid=? AND owner_uuid=?")){values.setString(1,to.toString());values.setString(2,instance);values.setString(3,from.toString());values.executeUpdate();}connection.commit();gearOwners.put(instance,to);return true;}catch(RuntimeException|SQLException error){connection.rollback();throw error;}finally{connection.setAutoCommit(true);}}catch(SQLException error){throw new IllegalStateException(error);}}
    synchronized Optional<String> equipmentValue(UUID owner,String instance,String key){
        UUID.fromString(instance);if(!key.matches("[a-z_]{1,40}"))throw new IllegalArgumentException("Invalid runtime key");
        try(var select=connection.prepareStatement("SELECT value_json FROM magic_equipment_runtime WHERE owner_uuid=? AND instance_uuid=? AND data_key=?")){select.setString(1,owner.toString());select.setString(2,instance);select.setString(3,key);try(var result=select.executeQuery()){return result.next()?Optional.of(result.getString(1)):Optional.empty();}}
        catch(SQLException error){throw new IllegalStateException(error);}
    }
    synchronized void equipmentValue(UUID owner,String instance,String key,String value){
        UUID.fromString(instance);if(!key.matches("[a-z_]{1,40}")||value==null||value.length()>200000)throw new IllegalArgumentException("Invalid runtime value");
        try(var save=connection.prepareStatement("INSERT INTO magic_equipment_runtime(owner_uuid,instance_uuid,data_key,value_json) VALUES(?,?,?,?) ON CONFLICT(owner_uuid,instance_uuid,data_key) DO UPDATE SET value_json=excluded.value_json")){save.setString(1,owner.toString());save.setString(2,instance);save.setString(3,key);save.setString(4,value);save.executeUpdate();}
        catch(SQLException error){throw new IllegalStateException(error);}
    }
    synchronized Optional<String> takeEquipmentValue(UUID owner,String instance,String key){
        UUID.fromString(instance);if(!key.matches("[a-z_]{1,40}"))throw new IllegalArgumentException("Invalid runtime key");
        try(var take=connection.prepareStatement("DELETE FROM magic_equipment_runtime WHERE owner_uuid=? AND instance_uuid=? AND data_key=? RETURNING value_json")){take.setString(1,owner.toString());take.setString(2,instance);take.setString(3,key);try(var result=take.executeQuery()){return result.next()?Optional.of(result.getString(1)):Optional.empty();}}
        catch(SQLException error){throw new IllegalStateException(error);}
    }

    record MagicStateRecord(long revision,net.monacraft.spellforge.equipment.MagicEquipmentState state) {}
    synchronized MagicStateRecord magicEquipment(UUID owner) {
        try(PreparedStatement select=connection.prepareStatement("SELECT revision,state_json FROM magic_equipment_state WHERE owner_uuid=?")) {
            select.setString(1,owner.toString());try(ResultSet result=select.executeQuery()) {
                if(!result.next())return new MagicStateRecord(0,net.monacraft.spellforge.equipment.MagicEquipmentState.empty());
                return new MagicStateRecord(result.getLong(1),gson.fromJson(result.getString(2),net.monacraft.spellforge.equipment.MagicEquipmentState.class));
            }
        }catch(SQLException error){throw new IllegalStateException(error);}
    }
    synchronized MagicStateRecord saveMagicEquipment(UUID owner,long expected,net.monacraft.spellforge.equipment.MagicEquipmentState state) {
        Objects.requireNonNull(state);String json=gson.toJson(state);if(json.length()>200000)throw new IllegalArgumentException("装備設定が大きすぎます");
        try {connection.setAutoCommit(false);try {
            long actual=magicEquipment(owner).revision();if(actual!=expected)throw new OptimisticConflict(actual);
            try(PreparedStatement save=connection.prepareStatement("INSERT INTO magic_equipment_state(owner_uuid,revision,state_json,updated_at) VALUES(?,?,?,?) ON CONFLICT(owner_uuid) DO UPDATE SET revision=excluded.revision,state_json=excluded.state_json,updated_at=excluded.updated_at")) {
                save.setString(1,owner.toString());save.setLong(2,actual+1);save.setString(3,json);save.setLong(4,System.currentTimeMillis());save.executeUpdate();
            }
            connection.commit();return new MagicStateRecord(actual+1,state);
        }catch(RuntimeException|SQLException error){connection.rollback();throw error;}finally{connection.setAutoCommit(true);}}
        catch(SQLException error){throw new IllegalStateException(error);}
    }

    synchronized boolean bedrockTapCast(UUID owner){
        try(var q=connection.prepareStatement("SELECT tap_cast FROM bedrock_spell_controls WHERE owner_uuid=?")){q.setString(1,owner.toString());try(var r=q.executeQuery()){return r.next()&&r.getInt(1)==1;}}catch(SQLException e){throw new IllegalStateException(e);}
    }
    synchronized void bedrockTapCast(UUID owner,boolean enabled){
        try(var q=connection.prepareStatement("INSERT INTO bedrock_spell_controls(owner_uuid,tap_cast) VALUES(?,?) ON CONFLICT(owner_uuid) DO UPDATE SET tap_cast=excluded.tap_cast")){q.setString(1,owner.toString());q.setInt(2,enabled?1:0);q.executeUpdate();}catch(SQLException e){throw new IllegalStateException(e);}
    }

    private void migrate() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS magic_equipment_owners(instance_uuid TEXT PRIMARY KEY,owner_uuid TEXT NOT NULL)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS magic_equipment_runtime(owner_uuid TEXT NOT NULL,instance_uuid TEXT NOT NULL,data_key TEXT NOT NULL,value_json TEXT NOT NULL,PRIMARY KEY(owner_uuid,instance_uuid,data_key))");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS magic_equipment_state(owner_uuid TEXT PRIMARY KEY, revision INTEGER NOT NULL, state_json TEXT NOT NULL, updated_at INTEGER NOT NULL)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS bedrock_spell_controls(owner_uuid TEXT PRIMARY KEY,tap_cast INTEGER NOT NULL CHECK(tap_cast IN (0,1)))");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS schema_migrations(version INTEGER PRIMARY KEY, applied_at INTEGER NOT NULL)");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS fragment_issuance(
                  instance_uuid TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL, fragment_id TEXT NOT NULL, level INTEGER NOT NULL,
                  issuer TEXT NOT NULL, source TEXT NOT NULL, issued_at INTEGER NOT NULL, revoked_at INTEGER
                )""");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS circuits(
                  circuit_uuid TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL, name TEXT NOT NULL, revision INTEGER NOT NULL,
                  schema_version INTEGER NOT NULL, circuit_json TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 0,
                  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
                )""");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS circuits_owner_idx ON circuits(owner_uuid, updated_at DESC)");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS upgrade_audit(
                  operation_uuid TEXT PRIMARY KEY, player_uuid TEXT NOT NULL, instance_uuid TEXT NOT NULL,
                  from_level INTEGER NOT NULL, to_level INTEGER NOT NULL, success INTEGER NOT NULL,
                  cost_json TEXT NOT NULL, created_at INTEGER NOT NULL
                )""");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS cast_audit(
                  cast_uuid TEXT PRIMARY KEY, player_uuid TEXT NOT NULL, circuit_uuid TEXT NOT NULL,
                  result_code TEXT NOT NULL, mana_cost REAL NOT NULL, runtime_cost INTEGER NOT NULL,
                  started_at INTEGER NOT NULL, finished_at INTEGER
                )""");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS neutral_stones(
                  instance_uuid TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL,
                  circuit_uuid TEXT, circuit_revision INTEGER, circuit_json TEXT,
                  uses_remaining INTEGER NOT NULL, issuer TEXT NOT NULL,
                  issued_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
                )""");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS neutral_stones_owner_idx ON neutral_stones(owner_uuid, updated_at DESC)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS neutral_stone_locks(instance_uuid TEXT PRIMARY KEY,owner_uuid TEXT NOT NULL,token TEXT NOT NULL,expected_uses INTEGER NOT NULL,FOREIGN KEY(instance_uuid) REFERENCES neutral_stones(instance_uuid))");
            statement.executeUpdate("DELETE FROM neutral_stone_locks");

            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS stored_fragments(
                  instance_uuid TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL, fragment_id TEXT NOT NULL,
                  level INTEGER NOT NULL, stored_at INTEGER NOT NULL,
                  FOREIGN KEY(instance_uuid) REFERENCES fragment_issuance(instance_uuid)
                )""");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS stored_fragments_owner_idx ON stored_fragments(owner_uuid, fragment_id, stored_at)");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS arc_spells(
                  spell_uuid TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL, name TEXT NOT NULL,
                  current_revision INTEGER NOT NULL, enabled INTEGER NOT NULL DEFAULT 0,
                  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
                )""");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS arc_spells_owner_idx ON arc_spells(owner_uuid, updated_at DESC)");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS arc_revisions(
                  spell_uuid TEXT NOT NULL, revision INTEGER NOT NULL, source TEXT NOT NULL,
                  source_hash TEXT NOT NULL, bytecode BLOB NOT NULL, capabilities TEXT NOT NULL,
                  requirements TEXT NOT NULL DEFAULT '',
                  created_at INTEGER NOT NULL, PRIMARY KEY(spell_uuid, revision),
                  FOREIGN KEY(spell_uuid) REFERENCES arc_spells(spell_uuid) ON DELETE CASCADE
                )""");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS arc_deploy_audit(
                  operation_uuid TEXT PRIMARY KEY, spell_uuid TEXT, owner_uuid TEXT NOT NULL,
                  requested_revision INTEGER NOT NULL, result_code TEXT NOT NULL,
                  source_hash TEXT, created_at INTEGER NOT NULL
                )""");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS arc_state(
                  owner_uuid TEXT NOT NULL, spell_uuid TEXT NOT NULL, state_key TEXT NOT NULL,
                  scope TEXT NOT NULL, type_tag TEXT NOT NULL, value_json TEXT NOT NULL,
                  schema_version INTEGER NOT NULL, expires_at INTEGER, updated_at INTEGER NOT NULL,
                  PRIMARY KEY(owner_uuid,spell_uuid,state_key,scope)
                )""");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS arc_state_expiry_idx ON arc_state(expires_at)");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS arc_core_bindings(
                  binding_uuid TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL,
                  circuit_uuid TEXT NOT NULL, node_uuid TEXT NOT NULL,
                  fragment_instance_uuid TEXT NOT NULL, arc_spell_uuid TEXT NOT NULL,
                  pinned_revision INTEGER, binding_mode TEXT NOT NULL,
                  schema_version INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                  UNIQUE(circuit_uuid,node_uuid),
                  FOREIGN KEY(circuit_uuid) REFERENCES circuits(circuit_uuid) ON DELETE CASCADE,
                  FOREIGN KEY(arc_spell_uuid) REFERENCES arc_spells(spell_uuid) ON DELETE CASCADE
                )""");
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS arc_core_owner_idx ON arc_core_bindings(owner_uuid,updated_at DESC)");
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS arc_core_audit(
                  operation_uuid TEXT PRIMARY KEY, owner_uuid TEXT NOT NULL, binding_uuid TEXT,
                  circuit_uuid TEXT NOT NULL, node_uuid TEXT NOT NULL, action TEXT NOT NULL,
                  result_code TEXT NOT NULL, details TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL
                )""");
            statement.executeUpdate("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(1, unixepoch())");
            statement.executeUpdate("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(2, unixepoch())");
        }
        ensureColumn("circuits","active_slot","INTEGER");
        try(var st=connection.createStatement()){
            st.executeUpdate("UPDATE circuits SET active_slot=0 WHERE active=1 AND active_slot IS NULL");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS spell_selection(owner_uuid TEXT PRIMARY KEY,circuit_uuid TEXT NOT NULL)");
        }
        ensureColumn("fragment_issuance", "consumed_circuit_uuid", "TEXT");
        ensureColumn("fragment_issuance", "consumed_at", "INTEGER");
        ensureColumn("arc_revisions", "requirements", "TEXT NOT NULL DEFAULT ''");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(3, unixepoch())");
            statement.executeUpdate("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(4, unixepoch())");
            statement.executeUpdate("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(5, unixepoch())");
            statement.executeUpdate("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(6, unixepoch())");
            statement.executeUpdate("INSERT OR IGNORE INTO schema_migrations(version, applied_at) VALUES(7, unixepoch())");
        }
    }

    private void ensureColumn(String table, String column, String definition) throws SQLException {
        boolean present = false;
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (result.next()) if (column.equalsIgnoreCase(result.getString("name"))) { present = true; break; }
        }
        if (!present) try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    synchronized void recordIssuance(FragmentInstance instance, String source) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO fragment_issuance(instance_uuid,owner_uuid,fragment_id,level,issuer,source,issued_at,revoked_at)
                VALUES(?,?,?,?,?,?,?,NULL)""")) {
            ps.setString(1, instance.instanceId().toString()); ps.setString(2, instance.ownerId().toString());
            ps.setString(3, instance.fragmentId()); ps.setInt(4, instance.level()); ps.setString(5, instance.issuer());
            ps.setString(6, source); ps.setLong(7, instance.issuedAt().toEpochMilli()); ps.executeUpdate();
        }
    }

    synchronized boolean isIssued(FragmentInstance instance) {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT 1 FROM fragment_issuance f
                WHERE f.instance_uuid=? AND f.owner_uuid=? AND f.fragment_id=? AND f.level=?
                  AND f.revoked_at IS NULL AND f.consumed_at IS NULL
                  AND NOT EXISTS(SELECT 1 FROM stored_fragments s WHERE s.instance_uuid=f.instance_uuid)""")) {
            ps.setString(1, instance.instanceId().toString()); ps.setString(2, instance.ownerId().toString());
            ps.setString(3, instance.fragmentId()); ps.setInt(4, instance.level());
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (SQLException ignored) { return false; }
    }

    /** Restores a valid HMAC-signed item when its issuance row predates ledger persistence. */
    synchronized boolean recoverSignedIssuance(FragmentInstance instance) {
        try {
            try (PreparedStatement existing = connection.prepareStatement(
                    "SELECT 1 FROM fragment_issuance WHERE instance_uuid=?")) {
                existing.setString(1, instance.instanceId().toString());
                try (ResultSet result = existing.executeQuery()) {
                    if (result.next()) return isIssued(instance);
                }
            }
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO fragment_issuance(instance_uuid,owner_uuid,fragment_id,level,issuer,source,issued_at,revoked_at,consumed_circuit_uuid,consumed_at)
                    VALUES(?,?,?,?,?,'signed-item-recovery',?,NULL,NULL,NULL)""")) {
                insert.setString(1, instance.instanceId().toString());
                insert.setString(2, instance.ownerId().toString());
                insert.setString(3, instance.fragmentId());
                insert.setInt(4, instance.level());
                insert.setString(5, instance.issuer());
                insert.setLong(6, instance.issuedAt().toEpochMilli());
                insert.executeUpdate();
            }
            return true;
        } catch (SQLException error) {
            return false;
        }
    }

    synchronized List<Circuit> circuits(UUID ownerId) {
        List<Circuit> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT circuit_json FROM circuits WHERE owner_uuid=? ORDER BY updated_at DESC")) {
            ps.setString(1, ownerId.toString());
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) result.add(gson.fromJson(rs.getString(1), Circuit.class)); }
        } catch (SQLException error) { throw new IllegalStateException(error); }
        return result;
    }

    synchronized Optional<Circuit> circuit(UUID circuitId) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT circuit_json FROM circuits WHERE circuit_uuid=?")) {
            ps.setString(1, circuitId.toString());
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? Optional.of(gson.fromJson(rs.getString(1), Circuit.class)) : Optional.empty(); }
        } catch (SQLException error) { throw new IllegalStateException(error); }
    }

    static final int MAX_ACTIVE_SPELLS=32;
    synchronized List<Circuit> activeCircuits(UUID owner){
        var result=new ArrayList<Circuit>();
        try(var q=connection.prepareStatement("SELECT circuit_json FROM circuits WHERE owner_uuid=? AND active=1 ORDER BY active_slot,created_at,circuit_uuid LIMIT 32")){
            q.setString(1,owner.toString());try(var r=q.executeQuery()){while(r.next())result.add(gson.fromJson(r.getString(1),Circuit.class));}
        }catch(SQLException e){throw new IllegalStateException(e);}return result;
    }
    synchronized boolean circuitActive(UUID owner,UUID id){return activeCircuits(owner).stream().anyMatch(c->c.circuitId().equals(id));}
    synchronized boolean selectCircuit(UUID owner,UUID id){
        if(!circuitActive(owner,id))return false;
        try(var q=connection.prepareStatement("INSERT INTO spell_selection VALUES(?,?) ON CONFLICT(owner_uuid) DO UPDATE SET circuit_uuid=excluded.circuit_uuid")){
            q.setString(1,owner.toString());q.setString(2,id.toString());q.executeUpdate();return true;
        }catch(SQLException e){throw new IllegalStateException(e);}
    }
    synchronized Optional<Circuit> activeCircuit(UUID ownerId){
        try(var q=connection.prepareStatement("SELECT c.circuit_json FROM circuits c LEFT JOIN spell_selection s ON s.owner_uuid=c.owner_uuid AND s.circuit_uuid=c.circuit_uuid WHERE c.owner_uuid=? AND c.active=1 ORDER BY (s.circuit_uuid IS NOT NULL) DESC,c.active_slot,c.created_at,c.circuit_uuid LIMIT 1")){
            q.setString(1,ownerId.toString());try(var r=q.executeQuery()){return r.next()?Optional.of(gson.fromJson(r.getString(1),Circuit.class)):Optional.empty();}
        }catch(SQLException e){throw new IllegalStateException(e);}
    }
    private int activationSlot(UUID owner,UUID id,boolean activateInactive)throws SQLException{
        try(var q=connection.prepareStatement("SELECT active,active_slot FROM circuits WHERE circuit_uuid=? AND owner_uuid=?")){
            q.setString(1,id.toString());q.setString(2,owner.toString());try(var r=q.executeQuery()){
                if(r.next()){if(r.getInt(1)==1)return r.getInt(2);if(!activateInactive)return -1;}
            }
        }
        if(!activateInactive)return -1;
        var used=new HashSet<Integer>();int activeCount=0;
        try(var q=connection.prepareStatement("SELECT active_slot FROM circuits WHERE owner_uuid=? AND active=1")){
            q.setString(1,owner.toString());try(var r=q.executeQuery()){while(r.next()){used.add(r.getInt(1));activeCount++;}}
        }
        if(activeCount>=MAX_ACTIVE_SPELLS)return -1;
        for(int i=0;i<MAX_ACTIVE_SPELLS;i++)if(!used.contains(i))return i;return -1;
    }

    synchronized boolean setCircuitActive(UUID circuitId, UUID ownerId, boolean active) {
        try {
            connection.setAutoCommit(false);
            try {
                boolean exists;
                try (PreparedStatement select = connection.prepareStatement(
                        "SELECT 1 FROM circuits WHERE circuit_uuid=? AND owner_uuid=?")) {
                    select.setString(1, circuitId.toString());
                    select.setString(2, ownerId.toString());
                    try (ResultSet result = select.executeQuery()) { exists = result.next(); }
                }
                if (!exists) {
                    connection.rollback();
                    return false;
                }
                int slot=active?activationSlot(ownerId,circuitId,true):-1;
                if(active&&slot<0){connection.rollback();return false;}
                try(var update=connection.prepareStatement("UPDATE circuits SET active=?,active_slot=? WHERE circuit_uuid=? AND owner_uuid=?")){
                    update.setInt(1,active?1:0);if(active)update.setInt(2,slot);else update.setNull(2,Types.INTEGER);
                    update.setString(3,circuitId.toString());update.setString(4,ownerId.toString());
                    if(update.executeUpdate()!=1){connection.rollback();return false;}
                }
                if(active)selectCircuit(ownerId,circuitId);
                connection.commit();
                return true;
            } catch (RuntimeException | SQLException error) {
                connection.rollback();
                throw error;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    synchronized Circuit save(Circuit circuit, long expectedRevision) {
        try {
            connection.setAutoCommit(false);
            try {
                Long actual = null;
                try (PreparedStatement select = connection.prepareStatement("SELECT revision FROM circuits WHERE circuit_uuid=?")) {
                    select.setString(1, circuit.circuitId().toString());
                    try (ResultSet rs = select.executeQuery()) { if (rs.next()) actual = rs.getLong(1); }
                }
                if (actual != null && actual != expectedRevision) throw new OptimisticConflict(actual);
                long revision = actual == null ? 1 : actual + 1;
                Circuit saved = new Circuit(circuit.circuitId(), circuit.ownerId(), circuit.name(), revision, circuit.schemaVersion(),
                        circuit.nodes(), circuit.edges(), circuit.createdAt(), java.time.Instant.now());
                int activeSlot=activationSlot(circuit.ownerId(),circuit.circuitId(),actual==null);

                try (PreparedStatement upsert = connection.prepareStatement("""
                    INSERT INTO circuits(circuit_uuid,owner_uuid,name,revision,schema_version,circuit_json,active,created_at,updated_at,active_slot)
                    VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(circuit_uuid) DO UPDATE SET name=excluded.name,revision=excluded.revision,
                    schema_version=excluded.schema_version,circuit_json=excluded.circuit_json,active=excluded.active,active_slot=excluded.active_slot,updated_at=excluded.updated_at""")) {
                    upsert.setString(1, saved.circuitId().toString()); upsert.setString(2, saved.ownerId().toString()); upsert.setString(3, saved.name());
                    upsert.setLong(4, saved.revision()); upsert.setInt(5, saved.schemaVersion()); upsert.setString(6, gson.toJson(saved));
                    upsert.setInt(7,activeSlot>=0?1:0);upsert.setLong(8,saved.createdAt().toEpochMilli());upsert.setLong(9,saved.updatedAt().toEpochMilli());
                    if(activeSlot>=0)upsert.setInt(10,activeSlot);else upsert.setNull(10,Types.INTEGER);upsert.executeUpdate();
                }
                if(activeSlot>=0)selectCircuit(saved.ownerId(),saved.circuitId());
                pruneArcCoreBindings(saved);
                connection.commit(); return saved;
            } catch (RuntimeException | SQLException error) { connection.rollback(); throw error; }
            finally { connection.setAutoCommit(true); }
        } catch (SQLException error) { throw new IllegalStateException(error); }
    }

    synchronized Circuit saveEmbedded(Circuit circuit,long expectedRevision,Set<UUID> newlyEmbedded,Collection<CircuitNode> returnedNodes){return saveEmbedded(circuit,expectedRevision,newlyEmbedded,returnedNodes,true);}
    synchronized Circuit saveEmbedded(Circuit circuit, long expectedRevision, Set<UUID> newlyEmbedded,
                                      Collection<CircuitNode> returnedNodes,boolean validForActivation) {
        try {
            connection.setAutoCommit(false);
            try {
                Long actual = null;
                String actualOwner = null;
                try (PreparedStatement select = connection.prepareStatement("SELECT revision,owner_uuid FROM circuits WHERE circuit_uuid=?")) {
                    select.setString(1, circuit.circuitId().toString());
                    try (ResultSet result = select.executeQuery()) {
                        if (result.next()) { actual = result.getLong(1); actualOwner = result.getString(2); }
                    }
                }
                if (actual != null && !circuit.ownerId().toString().equals(actualOwner)) throw new OwnershipMismatch();
                if (actual != null && actual != expectedRevision) throw new OptimisticConflict(actual);
                long now = System.currentTimeMillis();
                Map<String, Integer> returnCounts = new HashMap<>();
                for (CircuitNode node : returnedNodes) returnCounts.merge(node.fragmentId(), 1, Integer::sum);
                for (Map.Entry<String, Integer> entry : returnCounts.entrySet()) {
                    if (storedFragmentCount(circuit.ownerId(), entry.getKey()) + entry.getValue() > 255) {
                        throw new FragmentStorageFull(entry.getKey());
                    }
                }
                for (CircuitNode node : returnedNodes) {
                    try (PreparedStatement release = connection.prepareStatement("""
                            UPDATE fragment_issuance SET consumed_circuit_uuid=NULL,consumed_at=NULL
                            WHERE instance_uuid=? AND owner_uuid=? AND consumed_circuit_uuid=? AND consumed_at IS NOT NULL""")) {
                        release.setString(1, node.fragmentInstanceId().toString());
                        release.setString(2, circuit.ownerId().toString());
                        release.setString(3, circuit.circuitId().toString());
                        if (release.executeUpdate() != 1) throw new FragmentUnavailable(node.fragmentInstanceId());
                    }
                    try (PreparedStatement store = connection.prepareStatement("""
                            INSERT INTO stored_fragments(instance_uuid,owner_uuid,fragment_id,level,stored_at)
                            VALUES(?,?,?,?,?)""")) {
                        store.setString(1, node.fragmentInstanceId().toString());
                        store.setString(2, circuit.ownerId().toString());
                        store.setString(3, node.fragmentId());
                        store.setInt(4, node.level());
                        store.setLong(5, now);
                        store.executeUpdate();
                    }
                }
                for (UUID instanceId : newlyEmbedded) {
                    try (PreparedStatement consume = connection.prepareStatement("""
                            UPDATE fragment_issuance SET consumed_circuit_uuid=?,consumed_at=?
                            WHERE instance_uuid=? AND owner_uuid=? AND revoked_at IS NULL AND consumed_at IS NULL""")) {
                        consume.setString(1, circuit.circuitId().toString());
                        consume.setLong(2, now);
                        consume.setString(3, instanceId.toString());
                        consume.setString(4, circuit.ownerId().toString());
                        if (consume.executeUpdate() != 1) throw new FragmentUnavailable(instanceId);
                    }
                    try (PreparedStatement removeStored = connection.prepareStatement(
                            "DELETE FROM stored_fragments WHERE instance_uuid=? AND owner_uuid=?")) {
                        removeStored.setString(1, instanceId.toString());
                        removeStored.setString(2, circuit.ownerId().toString());
                        removeStored.executeUpdate();
                    }
                }
                long revision = actual == null ? 1 : actual + 1;
                Circuit saved = new Circuit(circuit.circuitId(), circuit.ownerId(), circuit.name(), revision,
                        circuit.schemaVersion(), circuit.nodes(), circuit.edges(), circuit.createdAt(), Instant.ofEpochMilli(now));
                int activeSlot=activationSlot(circuit.ownerId(),circuit.circuitId(),actual==null&&validForActivation);

                try (PreparedStatement upsert = connection.prepareStatement("""
                    INSERT INTO circuits(circuit_uuid,owner_uuid,name,revision,schema_version,circuit_json,active,created_at,updated_at,active_slot)
                    VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(circuit_uuid) DO UPDATE SET name=excluded.name,revision=excluded.revision,
                    schema_version=excluded.schema_version,circuit_json=excluded.circuit_json,active=excluded.active,active_slot=excluded.active_slot,updated_at=excluded.updated_at""")) {
                    upsert.setString(1, saved.circuitId().toString()); upsert.setString(2, saved.ownerId().toString()); upsert.setString(3, saved.name());
                    upsert.setLong(4, saved.revision()); upsert.setInt(5, saved.schemaVersion()); upsert.setString(6, gson.toJson(saved));
                    upsert.setInt(7,activeSlot>=0?1:0);upsert.setLong(8,saved.createdAt().toEpochMilli());upsert.setLong(9,saved.updatedAt().toEpochMilli());
                    if(activeSlot>=0)upsert.setInt(10,activeSlot);else upsert.setNull(10,Types.INTEGER);upsert.executeUpdate();
                }
                if(activeSlot>=0&&validForActivation)selectCircuit(saved.ownerId(),saved.circuitId());
                pruneArcCoreBindings(saved);
                connection.commit();
                return saved;
            } catch (RuntimeException | SQLException error) {
                connection.rollback();
                throw error;
            } finally { connection.setAutoCommit(true); }
        } catch (SQLException error) { throw new IllegalStateException(error); }
    }

    /** Idempotent virtual grant. Existing consumed/embedded instances are never re-created. */
    synchronized void grantStoredCustom(UUID owner,UUID instance,String source) {
        try {connection.setAutoCommit(false);try {
            try(var q=connection.prepareStatement("SELECT owner_uuid,fragment_id FROM fragment_issuance WHERE instance_uuid=?")) {
                q.setString(1,instance.toString());try(var r=q.executeQuery()){if(r.next()){if(!r.getString(1).equals(owner.toString())||!r.getString(2).equals("CUSTOM_FRAGMENT"))throw new IllegalArgumentException("使用権の所有者が一致しません");connection.commit();return;}}
            }
            if(storedFragmentCount(owner,"CUSTOM_FRAGMENT")>=255)throw new IllegalArgumentException("所持欠片の上限です。欠片を使用してから受け取ってください");
            recordIssuance(new FragmentInstance(instance,"CUSTOM_FRAGMENT",1,owner,source,Instant.now()),source);
            try(var i=connection.prepareStatement("INSERT INTO stored_fragments(instance_uuid,owner_uuid,fragment_id,level,stored_at) VALUES(?,?,'CUSTOM_FRAGMENT',1,?)")){i.setString(1,instance.toString());i.setString(2,owner.toString());i.setLong(3,System.currentTimeMillis());i.executeUpdate();}
            connection.commit();
        }catch(Exception e){connection.rollback();throw e;}finally{connection.setAutoCommit(true);}}
        catch(SQLException e){throw new IllegalStateException("欠片を保管できません",e);}
    }

    synchronized StoreFragmentResult storeFragment(FragmentInstance instance) {
        try {
            connection.setAutoCommit(false);
            try {
                boolean available;
                try (PreparedStatement check = connection.prepareStatement("""
                        SELECT 1 FROM fragment_issuance
                        WHERE instance_uuid=? AND owner_uuid=? AND fragment_id=? AND level=?
                          AND revoked_at IS NULL AND consumed_at IS NULL""")) {
                    check.setString(1, instance.instanceId().toString());
                    check.setString(2, instance.ownerId().toString());
                    check.setString(3, instance.fragmentId());
                    check.setInt(4, instance.level());
                    try (ResultSet result = check.executeQuery()) { available = result.next(); }
                }
                if (!available) {
                    connection.rollback();
                    return new StoreFragmentResult(false, storedFragmentCount(instance.ownerId(), instance.fragmentId()), "UNAVAILABLE");
                }
                int count = storedFragmentCount(instance.ownerId(), instance.fragmentId());
                if (count >= 255) {
                    connection.rollback();
                    return new StoreFragmentResult(false, count, "LIMIT");
                }
                try (PreparedStatement insert = connection.prepareStatement("""
                        INSERT INTO stored_fragments(instance_uuid,owner_uuid,fragment_id,level,stored_at)
                        VALUES(?,?,?,?,?)""")) {
                    insert.setString(1, instance.instanceId().toString());
                    insert.setString(2, instance.ownerId().toString());
                    insert.setString(3, instance.fragmentId());
                    insert.setInt(4, instance.level());
                    insert.setLong(5, System.currentTimeMillis());
                    insert.executeUpdate();
                }
                connection.commit();
                return new StoreFragmentResult(true, count + 1, "OK");
            } catch (SQLException error) {
                connection.rollback();
                if (error.getErrorCode() == 19) return new StoreFragmentResult(false,
                        storedFragmentCount(instance.ownerId(), instance.fragmentId()), "DUPLICATE");
                throw error;
            } finally { connection.setAutoCommit(true); }
        } catch (SQLException error) { throw new IllegalStateException("Could not store fragment", error); }
    }

    synchronized List<net.monacraft.spellforge.model.SpellModel.OwnedFragment> storedFragments(UUID ownerId) {
        List<net.monacraft.spellforge.model.SpellModel.OwnedFragment> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT instance_uuid,fragment_id,level FROM stored_fragments
                WHERE owner_uuid=? ORDER BY stored_at,instance_uuid""")) {
            statement.setString(1, ownerId.toString());
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) result.add(new net.monacraft.spellforge.model.SpellModel.OwnedFragment(
                        UUID.fromString(rows.getString(1)), rows.getString(2), rows.getInt(3)));
            }
            return result;
        } catch (SQLException error) { throw new IllegalStateException("Could not read stored fragments", error); }
    }

    synchronized Optional<net.monacraft.spellforge.model.SpellModel.OwnedFragment> storedFragment(UUID ownerId, UUID instanceId) {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT fragment_id,level FROM stored_fragments WHERE owner_uuid=? AND instance_uuid=?""")) {
            statement.setString(1, ownerId.toString());
            statement.setString(2, instanceId.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? Optional.of(new net.monacraft.spellforge.model.SpellModel.OwnedFragment(
                        instanceId, row.getString(1), row.getInt(2))) : Optional.empty();
            }
        } catch (SQLException error) { throw new IllegalStateException("Could not read stored fragment", error); }
    }

    private int storedFragmentCount(UUID ownerId, String fragmentId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM stored_fragments WHERE owner_uuid=? AND fragment_id=?")) {
            statement.setString(1, ownerId.toString());
            statement.setString(2, fragmentId);
            try (ResultSet result = statement.executeQuery()) { return result.next() ? result.getInt(1) : 0; }
        }
    }

    private synchronized void backfillEmbeddedFragments() {
        try (PreparedStatement circuits = connection.prepareStatement("SELECT circuit_uuid,circuit_json FROM circuits");
             ResultSet result = circuits.executeQuery();
             PreparedStatement consume = connection.prepareStatement("""
                     UPDATE fragment_issuance SET consumed_circuit_uuid=?,consumed_at=?
                     WHERE instance_uuid=? AND revoked_at IS NULL AND consumed_at IS NULL""")) {
            long now = System.currentTimeMillis();
            while (result.next()) {
                String circuitId = result.getString(1);
                Circuit circuit = gson.fromJson(result.getString(2), Circuit.class);
                for (CircuitNode node : circuit.nodes()) {
                    consume.setString(1, circuitId);
                    consume.setLong(2, now);
                    consume.setString(3, node.fragmentInstanceId().toString());
                    consume.addBatch();
                }
            }
            consume.executeBatch();
            try (Statement cleanup = connection.createStatement()) {
                cleanup.executeUpdate("DELETE FROM stored_fragments WHERE instance_uuid IN (SELECT instance_uuid FROM fragment_issuance WHERE consumed_at IS NOT NULL)");
            }
        } catch (SQLException error) { throw new IllegalStateException("Could not migrate embedded fragments", error); }
    }

    synchronized boolean deleteCircuit(UUID circuitId, UUID ownerId) {
        try {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement select = connection.prepareStatement(
                        "SELECT 1 FROM circuits WHERE circuit_uuid=? AND owner_uuid=?")) {
                    select.setString(1, circuitId.toString());
                    select.setString(2, ownerId.toString());
                    try (ResultSet result = select.executeQuery()) {
                        if (!result.next()) {
                            connection.rollback();
                            return false;
                        }
                    }
                }
                try (PreparedStatement delete = connection.prepareStatement(
                        "DELETE FROM circuits WHERE circuit_uuid=? AND owner_uuid=?")) {
                    delete.setString(1, circuitId.toString());
                    delete.setString(2, ownerId.toString());
                    if (delete.executeUpdate() != 1) {
                        connection.rollback();
                        return false;
                    }
                }
                connection.commit();
                return true;
            } catch (RuntimeException | SQLException error) {
                connection.rollback();
                throw error;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    record SocketReservation(UUID instance,int uses){}
    synchronized boolean neutralStoneLocked(UUID instance){try(var q=connection.prepareStatement("SELECT 1 FROM neutral_stone_locks WHERE instance_uuid=?")){q.setString(1,instance.toString());try(var r=q.executeQuery()){return r.next();}}catch(SQLException error){throw new IllegalStateException(error);}}
    synchronized boolean reserveSocketStones(UUID owner,UUID token,List<SocketReservation> stones){
        if(stones.size()>3||stones.stream().map(SocketReservation::instance).distinct().count()!=stones.size())throw new IllegalArgumentException("Invalid socket reservation");
        try{connection.setAutoCommit(false);try{for(var stone:stones){try(var insert=connection.prepareStatement("INSERT INTO neutral_stone_locks(instance_uuid,owner_uuid,token,expected_uses) SELECT instance_uuid,owner_uuid,?,uses_remaining FROM neutral_stones WHERE instance_uuid=? AND owner_uuid=? AND uses_remaining=? AND uses_remaining>0 AND NOT EXISTS(SELECT 1 FROM neutral_stone_locks l WHERE l.instance_uuid=neutral_stones.instance_uuid)")){insert.setString(1,token.toString());insert.setString(2,stone.instance().toString());insert.setString(3,owner.toString());insert.setInt(4,stone.uses());if(insert.executeUpdate()!=1){connection.rollback();return false;}}}connection.commit();return true;}catch(RuntimeException|SQLException error){connection.rollback();throw error;}finally{connection.setAutoCommit(true);}}catch(SQLException error){throw new IllegalStateException(error);}
    }
    synchronized void releaseSocketStones(UUID owner,UUID token){try(var clear=connection.prepareStatement("DELETE FROM neutral_stone_locks WHERE owner_uuid=? AND token=?")){clear.setString(1,owner.toString());clear.setString(2,token.toString());clear.executeUpdate();}catch(SQLException error){throw new IllegalStateException(error);}}
    synchronized double equipmentEnergy(UUID owner,String instance){double value=Double.parseDouble(equipmentValue(owner,instance,"energy").orElse("0"));if(!Double.isFinite(value)||value<0||value>1000000)throw new IllegalStateException("Invalid equipment energy");return value;}
    synchronized boolean adjustEquipmentEnergy(UUID owner,String instance,double delta,double capacity){if(!Double.isFinite(delta)||!Double.isFinite(capacity)||capacity<0||capacity>1000000)throw new IllegalArgumentException("Invalid energy change");double current=equipmentEnergy(owner,instance),next=current+delta;if(next<-.000001||next>capacity+.000001)return false;equipmentValue(owner,instance,"energy",Double.toString(Math.max(0,next)));return true;}
    synchronized void settleSocketStones(UUID owner,UUID token,Map<UUID,Integer> consumed,String equipment,Double expectedEnergy,Double newEnergy){
        if(consumed.size()>3||consumed.values().stream().anyMatch(n->n<0||n>20))throw new IllegalArgumentException("Invalid socket consumption");
        try{connection.setAutoCommit(false);try{Map<UUID,Integer> locked=new HashMap<>();try(var q=connection.prepareStatement("SELECT instance_uuid,expected_uses FROM neutral_stone_locks WHERE owner_uuid=? AND token=?")){q.setString(1,owner.toString());q.setString(2,token.toString());try(var r=q.executeQuery()){while(r.next())locked.put(UUID.fromString(r.getString(1)),r.getInt(2));}}
            for(var entry:consumed.entrySet()){Integer expected=locked.get(entry.getKey());if(expected==null||entry.getValue()>expected)throw new IllegalStateException("魔石の予約が変わっています");if(entry.getValue()==0)continue;try(var q=connection.prepareStatement("UPDATE neutral_stones SET uses_remaining=uses_remaining-?,updated_at=? WHERE instance_uuid=? AND owner_uuid=? AND uses_remaining=?")){q.setInt(1,entry.getValue());q.setLong(2,System.currentTimeMillis());q.setString(3,entry.getKey().toString());q.setString(4,owner.toString());q.setInt(5,expected);if(q.executeUpdate()!=1)throw new IllegalStateException("魔石の残量が変わっています");}}
            if(expectedEnergy!=null){if(newEnergy==null||!Double.isFinite(newEnergy)||newEnergy<0||newEnergy>1000000||Math.abs(equipmentEnergy(owner,equipment)-expectedEnergy)>.000001)throw new IllegalStateException("蓄積MPが変わっています");equipmentValue(owner,equipment,"energy",Double.toString(newEnergy));}
            releaseSocketStones(owner,token);connection.commit();
        }catch(RuntimeException|SQLException error){connection.rollback();throw error;}finally{connection.setAutoCommit(true);}}catch(SQLException error){throw new IllegalStateException(error);}
    }

    synchronized void registerNeutralStone(UUID instanceId, UUID ownerId, int uses, String issuer, long issuedAt) {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO neutral_stones(instance_uuid,owner_uuid,circuit_uuid,circuit_revision,circuit_json,
                  uses_remaining,issuer,issued_at,updated_at) VALUES(?,?,NULL,NULL,NULL,?,?,?,?)""")) {
            statement.setString(1, instanceId.toString());
            statement.setString(2, ownerId.toString());
            statement.setInt(3, uses);
            statement.setString(4, issuer);
            statement.setLong(5, issuedAt);
            statement.setLong(6, issuedAt);
            statement.executeUpdate();
        } catch (SQLException error) { throw new IllegalStateException("Could not register neutral stone", error); }
    }

    synchronized Optional<NeutralStoneRecord> neutralStone(UUID instanceId) {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT owner_uuid,circuit_json,uses_remaining,issuer,issued_at
                FROM neutral_stones WHERE instance_uuid=?""")) {
            statement.setString(1, instanceId.toString());
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return Optional.empty();
                String circuitJson = result.getString(2);
                return Optional.of(new NeutralStoneRecord(instanceId, UUID.fromString(result.getString(1)),
                        circuitJson == null ? null : gson.fromJson(circuitJson, Circuit.class),
                        result.getInt(3), result.getString(4), result.getLong(5)));
            }
        } catch (SQLException error) { throw new IllegalStateException("Could not read neutral stone", error); }
    }

    synchronized boolean recoverSignedNeutralStone(UUID instanceId, UUID ownerId, int uses, long issuedAt, Circuit circuit) {
        if (uses < 1 || uses > 5) return false;
        try {
            if (neutralStone(instanceId).isPresent()) return true;
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO neutral_stones(instance_uuid,owner_uuid,circuit_uuid,circuit_revision,circuit_json,
                      uses_remaining,issuer,issued_at,updated_at) VALUES(?,?,?,?,?,?,'signed-item-recovery',?,?)""")) {
                statement.setString(1, instanceId.toString());
                statement.setString(2, ownerId.toString());
                if (circuit == null) {
                    statement.setNull(3, Types.VARCHAR); statement.setNull(4, Types.BIGINT); statement.setNull(5, Types.VARCHAR);
                } else {
                    statement.setString(3, circuit.circuitId().toString()); statement.setLong(4, circuit.revision());
                    statement.setString(5, gson.toJson(circuit));
                }
                statement.setInt(6, uses); statement.setLong(7, issuedAt); statement.setLong(8, System.currentTimeMillis());
                statement.executeUpdate();
                return true;
            }
        } catch (SQLException error) { return false; }
    }

    synchronized boolean bindNeutralStone(UUID instanceId, UUID ownerId, Circuit circuit) {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE neutral_stones SET circuit_uuid=?,circuit_revision=?,circuit_json=?,updated_at=?
                WHERE instance_uuid=? AND owner_uuid=? AND circuit_uuid IS NULL AND uses_remaining>0 AND NOT EXISTS(SELECT 1 FROM neutral_stone_locks l WHERE l.instance_uuid=neutral_stones.instance_uuid)""")) {
            statement.setString(1, circuit.circuitId().toString());
            statement.setLong(2, circuit.revision());
            statement.setString(3, gson.toJson(circuit));
            statement.setLong(4, System.currentTimeMillis());
            statement.setString(5, instanceId.toString());
            statement.setString(6, ownerId.toString());
            return statement.executeUpdate() == 1;
        } catch (SQLException error) { throw new IllegalStateException("Could not bind neutral stone", error); }
    }

    synchronized boolean transferNeutralStone(UUID instanceId, UUID previousOwner, UUID newOwner, int expectedUses) {
        if (previousOwner.equals(newOwner) || expectedUses < 1) return previousOwner.equals(newOwner);
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE neutral_stones SET owner_uuid=?,updated_at=?
                WHERE instance_uuid=? AND owner_uuid=? AND uses_remaining=? AND NOT EXISTS(SELECT 1 FROM neutral_stone_locks l WHERE l.instance_uuid=neutral_stones.instance_uuid)""")) {
            statement.setString(1, newOwner.toString());
            statement.setLong(2, System.currentTimeMillis());
            statement.setString(3, instanceId.toString());
            statement.setString(4, previousOwner.toString());
            statement.setInt(5, expectedUses);
            return statement.executeUpdate() == 1;
        } catch (SQLException error) { throw new IllegalStateException("Could not transfer neutral stone", error); }
    }

    synchronized boolean consumeNeutralStone(UUID instanceId, UUID ownerId, int expectedUses) {
        if (expectedUses < 1) return false;
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE neutral_stones SET uses_remaining=uses_remaining-1,updated_at=?
                WHERE instance_uuid=? AND owner_uuid=? AND uses_remaining=? AND NOT EXISTS(SELECT 1 FROM neutral_stone_locks l WHERE l.instance_uuid=neutral_stones.instance_uuid)""")) {
            statement.setLong(1, System.currentTimeMillis());
            statement.setString(2, instanceId.toString());
            statement.setString(3, ownerId.toString());
            statement.setInt(4, expectedUses);
            return statement.executeUpdate() == 1;
        } catch (SQLException error) { throw new IllegalStateException("Could not consume neutral stone", error); }
    }

    synchronized void auditCast(UUID castId, UUID playerId, UUID circuitId, String result, double mana, int runtime, long startedAt, Long finishedAt) {
        try (PreparedStatement ps = connection.prepareStatement("INSERT OR REPLACE INTO cast_audit VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setString(1, castId.toString()); ps.setString(2, playerId.toString()); ps.setString(3, circuitId.toString());
            ps.setString(4, result); ps.setDouble(5, mana); ps.setInt(6, runtime); ps.setLong(7, startedAt);
            if (finishedAt == null) ps.setNull(8, Types.BIGINT); else ps.setLong(8, finishedAt); ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    synchronized void auditUpgrade(UUID operationId, UUID playerId, UUID instanceId, int from, int to, boolean success, String costJson) {
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO upgrade_audit VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setString(1, operationId.toString()); ps.setString(2, playerId.toString()); ps.setString(3, instanceId.toString());
            ps.setInt(4, from); ps.setInt(5, to); ps.setInt(6, success ? 1 : 0); ps.setString(7, costJson); ps.setLong(8, System.currentTimeMillis()); ps.executeUpdate();
        } catch (SQLException error) { throw new IllegalStateException("Could not audit upgrade", error); }
    }

    synchronized String auditSummary(UUID playerId) {
        return "fragments=" + count("fragment_issuance", "owner_uuid", playerId) + ", circuits=" + count("circuits", "owner_uuid", playerId)
                + ", casts=" + count("cast_audit", "player_uuid", playerId) + ", upgrades=" + count("upgrade_audit", "player_uuid", playerId);
    }

    synchronized List<ArcSpellSummary> arcSpells(UUID ownerId) {
        List<ArcSpellSummary> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT spell_uuid,name,current_revision,enabled,updated_at FROM arc_spells WHERE owner_uuid=? ORDER BY updated_at DESC")) {
            ps.setString(1, ownerId.toString());
            try (ResultSet rows = ps.executeQuery()) {
                while (rows.next()) result.add(new ArcSpellSummary(UUID.fromString(rows.getString(1)), rows.getString(2),
                        rows.getLong(3), rows.getInt(4) != 0, rows.getLong(5)));
            }
            return result;
        } catch (SQLException error) { throw new IllegalStateException("Could not list ArcSys spells", error); }
    }

    synchronized Optional<ArcSpellRevision> arcSpell(UUID spellId, UUID ownerId) {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT s.name,s.current_revision,s.enabled,r.source,r.source_hash,r.capabilities,r.requirements,r.created_at
                FROM arc_spells s JOIN arc_revisions r ON r.spell_uuid=s.spell_uuid AND r.revision=s.current_revision
                WHERE s.spell_uuid=? AND s.owner_uuid=?""")) {
            ps.setString(1, spellId.toString()); ps.setString(2, ownerId.toString());
            try (ResultSet row = ps.executeQuery()) {
                if (!row.next()) return Optional.empty();
                return Optional.of(new ArcSpellRevision(spellId, row.getString(1), row.getLong(2), row.getInt(3) != 0,
                        row.getString(4), row.getString(5), row.getString(6), row.getString(7), row.getLong(8)));
            }
        } catch (SQLException error) { throw new IllegalStateException("Could not open ArcSys spell", error); }
    }

    synchronized Optional<ArcSpellRevision> arcSpell(UUID spellId, UUID ownerId, long revision) {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT s.name,r.revision,s.enabled,r.source,r.source_hash,r.capabilities,r.requirements,r.created_at
                FROM arc_spells s JOIN arc_revisions r ON r.spell_uuid=s.spell_uuid
                WHERE s.spell_uuid=? AND s.owner_uuid=? AND r.revision=?""")) {
            ps.setString(1, spellId.toString()); ps.setString(2, ownerId.toString()); ps.setLong(3, revision);
            try (ResultSet row = ps.executeQuery()) {
                if (!row.next()) return Optional.empty();
                return Optional.of(new ArcSpellRevision(spellId, row.getString(1), row.getLong(2), row.getInt(3) != 0,
                        row.getString(4), row.getString(5), row.getString(6), row.getString(7), row.getLong(8)));
            }
        } catch (SQLException error) { throw new IllegalStateException("Could not open ArcSys revision", error); }
    }

    synchronized ArcCoreBinding saveArcCoreBinding(ArcCoreBinding requested) {
        long now = System.currentTimeMillis();
        ArcCoreBinding binding = requested.bindingId() == null
                ? new ArcCoreBinding(UUID.randomUUID(), requested.ownerId(), requested.circuitId(), requested.nodeId(),
                requested.fragmentInstanceId(), requested.spellId(), requested.pinnedRevision(), requested.mode(), 1, now, now)
                : new ArcCoreBinding(requested.bindingId(), requested.ownerId(), requested.circuitId(), requested.nodeId(),
                requested.fragmentInstanceId(), requested.spellId(), requested.pinnedRevision(), requested.mode(),
                Math.max(1, requested.schemaVersion()), requested.createdAt() <= 0 ? now : requested.createdAt(), now);
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO arc_core_bindings(binding_uuid,owner_uuid,circuit_uuid,node_uuid,fragment_instance_uuid,
                  arc_spell_uuid,pinned_revision,binding_mode,schema_version,created_at,updated_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(circuit_uuid,node_uuid) DO UPDATE SET
                  binding_uuid=excluded.binding_uuid,owner_uuid=excluded.owner_uuid,
                  fragment_instance_uuid=excluded.fragment_instance_uuid,arc_spell_uuid=excluded.arc_spell_uuid,
                  pinned_revision=excluded.pinned_revision,binding_mode=excluded.binding_mode,
                  schema_version=excluded.schema_version,updated_at=excluded.updated_at""")) {
            statement.setString(1, binding.bindingId().toString()); statement.setString(2, binding.ownerId().toString());
            statement.setString(3, binding.circuitId().toString()); statement.setString(4, binding.nodeId().toString());
            statement.setString(5, binding.fragmentInstanceId().toString()); statement.setString(6, binding.spellId().toString());
            if (binding.pinnedRevision() == null) statement.setNull(7, Types.BIGINT); else statement.setLong(7, binding.pinnedRevision());
            statement.setString(8, binding.mode()); statement.setInt(9, binding.schemaVersion());
            statement.setLong(10, binding.createdAt()); statement.setLong(11, binding.updatedAt()); statement.executeUpdate();
            auditArcCore(binding.ownerId(), binding.bindingId(), binding.circuitId(), binding.nodeId(), "BIND", "OK", "");
            return binding;
        } catch (SQLException error) { throw new IllegalStateException("Could not save ArcSys core binding", error); }
    }

    synchronized Optional<ArcCoreBinding> arcCoreBinding(UUID circuitId, UUID nodeId) {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT binding_uuid,owner_uuid,fragment_instance_uuid,arc_spell_uuid,pinned_revision,binding_mode,
                       schema_version,created_at,updated_at FROM arc_core_bindings WHERE circuit_uuid=? AND node_uuid=?""")) {
            statement.setString(1, circuitId.toString()); statement.setString(2, nodeId.toString());
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) return Optional.empty();
                return Optional.of(new ArcCoreBinding(UUID.fromString(row.getString(1)), UUID.fromString(row.getString(2)),
                        circuitId, nodeId, UUID.fromString(row.getString(3)), UUID.fromString(row.getString(4)),
                        row.getObject(5) == null ? null : row.getLong(5), row.getString(6), row.getInt(7), row.getLong(8), row.getLong(9)));
            }
        } catch (SQLException error) { throw new IllegalStateException("Could not read ArcSys core binding", error); }
    }

    synchronized List<ArcCoreBinding> arcCoreBindings(UUID ownerId) {
        List<ArcCoreBinding> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT binding_uuid,circuit_uuid,node_uuid,fragment_instance_uuid,arc_spell_uuid,pinned_revision,
                       binding_mode,schema_version,created_at,updated_at FROM arc_core_bindings
                WHERE owner_uuid=? ORDER BY updated_at DESC""")) {
            statement.setString(1, ownerId.toString());
            try (ResultSet row = statement.executeQuery()) { while (row.next()) result.add(new ArcCoreBinding(
                    UUID.fromString(row.getString(1)), ownerId, UUID.fromString(row.getString(2)), UUID.fromString(row.getString(3)),
                    UUID.fromString(row.getString(4)), UUID.fromString(row.getString(5)), row.getObject(6) == null ? null : row.getLong(6),
                    row.getString(7), row.getInt(8), row.getLong(9), row.getLong(10))); }
            return result;
        } catch (SQLException error) { throw new IllegalStateException("Could not list ArcSys core bindings", error); }
    }

    synchronized boolean deleteArcCoreBinding(UUID ownerId, UUID circuitId, UUID nodeId) {
        Optional<ArcCoreBinding> existing = arcCoreBinding(circuitId, nodeId);
        if (existing.isEmpty() || !existing.get().ownerId().equals(ownerId)) return false;
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM arc_core_bindings WHERE owner_uuid=? AND circuit_uuid=? AND node_uuid=?")) {
            statement.setString(1, ownerId.toString()); statement.setString(2, circuitId.toString()); statement.setString(3, nodeId.toString());
            boolean deleted = statement.executeUpdate() == 1;
            if (deleted) auditArcCore(ownerId, existing.get().bindingId(), circuitId, nodeId, "UNBIND", "OK", "");
            return deleted;
        } catch (SQLException error) { throw new IllegalStateException("Could not delete ArcSys core binding", error); }
    }

    private void pruneArcCoreBindings(Circuit circuit) throws SQLException {
        Map<UUID, UUID> valid = new HashMap<>();
        for (CircuitNode node : circuit.nodes()) if (node.fragmentId().equals("ARCSYS_CORE"))
            valid.put(node.nodeId(), node.fragmentInstanceId());
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT node_uuid,fragment_instance_uuid FROM arc_core_bindings WHERE circuit_uuid=?");
             PreparedStatement delete = connection.prepareStatement(
                     "DELETE FROM arc_core_bindings WHERE circuit_uuid=? AND node_uuid=?")) {
            select.setString(1, circuit.circuitId().toString());
            try (ResultSet rows = select.executeQuery()) { while (rows.next()) {
                UUID nodeId = UUID.fromString(rows.getString(1)); UUID instanceId = UUID.fromString(rows.getString(2));
                if (instanceId.equals(valid.get(nodeId))) continue;
                delete.setString(1, circuit.circuitId().toString()); delete.setString(2, nodeId.toString()); delete.addBatch();
            }}
            delete.executeBatch();
        }
    }

    synchronized void auditArcCore(UUID ownerId, UUID bindingId, UUID circuitId, UUID nodeId,
                                   String action, String result, String details) {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO arc_core_audit VALUES(?,?,?,?,?,?,?,?,?)")) {
            statement.setString(1, UUID.randomUUID().toString()); statement.setString(2, ownerId.toString());
            if (bindingId == null) statement.setNull(3, Types.VARCHAR); else statement.setString(3, bindingId.toString());
            statement.setString(4, circuitId.toString()); statement.setString(5, nodeId.toString());
            statement.setString(6, action); statement.setString(7, result); statement.setString(8, Objects.requireNonNullElse(details, ""));
            statement.setLong(9, System.currentTimeMillis()); statement.executeUpdate();
        } catch (SQLException error) { throw new IllegalStateException("Could not audit ArcSys core", error); }
    }

    synchronized ArcSpellRevision deployArcSpell(UUID ownerId, UUID requestedId, long expectedRevision,
                                                  String name, String source, String hash, byte[] bytecode,
                                                  String capabilities, String requirements) {
        UUID spellId = requestedId == null ? UUID.randomUUID() : requestedId;
        long now = System.currentTimeMillis();
        try {
            connection.setAutoCommit(false);
            try {
                Long actual = null;
                try (PreparedStatement select = connection.prepareStatement("SELECT current_revision,owner_uuid FROM arc_spells WHERE spell_uuid=?")) {
                    select.setString(1, spellId.toString());
                    try (ResultSet row = select.executeQuery()) {
                        if (row.next()) {
                            if (!ownerId.toString().equals(row.getString(2))) throw new OwnershipMismatch();
                            actual = row.getLong(1);
                        }
                    }
                }
                if (actual == null && expectedRevision > 0) throw new OptimisticConflict(0);
                if (actual != null && actual != expectedRevision) throw new OptimisticConflict(actual);
                long revision = actual == null ? 1 : actual + 1;
                try (PreparedStatement upsert = connection.prepareStatement("""
                        INSERT INTO arc_spells(spell_uuid,owner_uuid,name,current_revision,enabled,created_at,updated_at)
                        VALUES(?,?,?,?,0,?,?) ON CONFLICT(spell_uuid) DO UPDATE SET
                        name=excluded.name,current_revision=excluded.current_revision,updated_at=excluded.updated_at""")) {
                    upsert.setString(1, spellId.toString()); upsert.setString(2, ownerId.toString()); upsert.setString(3, name);
                    upsert.setLong(4, revision); upsert.setLong(5, now); upsert.setLong(6, now); upsert.executeUpdate();
                }
                try (PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO arc_revisions(spell_uuid,revision,source,source_hash,bytecode,capabilities,requirements,created_at) VALUES(?,?,?,?,?,?,?,?)")) {
                    insert.setString(1, spellId.toString()); insert.setLong(2, revision); insert.setString(3, source);
                    insert.setString(4, hash); insert.setBytes(5, bytecode); insert.setString(6, capabilities);
                    insert.setString(7, requirements); insert.setLong(8, now); insert.executeUpdate();
                }
                auditArcDeploy(UUID.randomUUID(), spellId, ownerId, expectedRevision, "DEPLOYED", hash, now);
                connection.commit();
                return new ArcSpellRevision(spellId, name, revision, false, source, hash, capabilities, requirements, now);
            } catch (RuntimeException | SQLException error) {
                connection.rollback(); throw error;
            } finally { connection.setAutoCommit(true); }
        } catch (SQLException error) { throw new IllegalStateException("Could not deploy ArcSys spell", error); }
    }

    synchronized List<ArcDeployAudit> arcDeployHistory(UUID ownerId, int limit) {
        List<ArcDeployAudit> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT spell_uuid,requested_revision,result_code,source_hash,created_at
                FROM arc_deploy_audit WHERE owner_uuid=? ORDER BY created_at DESC LIMIT ?""")) {
            ps.setString(1, ownerId.toString()); ps.setInt(2, Math.max(1, Math.min(limit, 100)));
            try (ResultSet rows = ps.executeQuery()) {
                while (rows.next()) result.add(new ArcDeployAudit(
                        rows.getString(1) == null ? null : UUID.fromString(rows.getString(1)), rows.getLong(2),
                        rows.getString(3), rows.getString(4), rows.getLong(5)));
            }
            return result;
        } catch (SQLException error) { throw new IllegalStateException("Could not read ArcSys audit", error); }
    }

    synchronized void putArcState(UUID ownerId, UUID spellId, String key, String scope, Object value,
                                  int schemaVersion, Long expiresAt) {
        Objects.requireNonNull(ownerId); Objects.requireNonNull(spellId); Objects.requireNonNull(key); Objects.requireNonNull(scope);
        if (key.isBlank() || key.length() > 64) throw new IllegalArgumentException("state key");
        if (!scope.equals("PLAYER") && !scope.equals("SPELL")) throw new IllegalArgumentException("persistent scope");
        if (schemaVersion < 1) throw new IllegalArgumentException("schemaVersion");
        String type = arcStateType(value);
        String json = gson.toJson(value);
        if (json.length() > 8_192) throw new IllegalArgumentException("state value too large");
        long now = System.currentTimeMillis();
        if (expiresAt != null && expiresAt <= now) throw new IllegalArgumentException("state already expired");
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO arc_state(owner_uuid,spell_uuid,state_key,scope,type_tag,value_json,schema_version,expires_at,updated_at)
                VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(owner_uuid,spell_uuid,state_key,scope) DO UPDATE SET
                type_tag=excluded.type_tag,value_json=excluded.value_json,schema_version=excluded.schema_version,
                expires_at=excluded.expires_at,updated_at=excluded.updated_at""")) {
            statement.setString(1, ownerId.toString()); statement.setString(2, spellId.toString());
            statement.setString(3, key); statement.setString(4, scope); statement.setString(5, type);
            statement.setString(6, json); statement.setInt(7, schemaVersion);
            if (expiresAt == null) statement.setNull(8, Types.BIGINT); else statement.setLong(8, expiresAt);
            statement.setLong(9, now); statement.executeUpdate();
        } catch (SQLException error) { throw new IllegalStateException("Could not save ArcSys state", error); }
    }

    synchronized Optional<ArcStateRecord> arcState(UUID ownerId, UUID spellId, String key, String scope, long now) {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT type_tag,value_json,schema_version,expires_at,updated_at FROM arc_state
                WHERE owner_uuid=? AND spell_uuid=? AND state_key=? AND scope=?""")) {
            statement.setString(1, ownerId.toString()); statement.setString(2, spellId.toString());
            statement.setString(3, key); statement.setString(4, scope);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) return Optional.empty();
                Long expires = row.getObject(4) == null ? null : row.getLong(4);
                if (expires != null && expires <= now) {
                    deleteArcState(ownerId, spellId, key, scope);
                    return Optional.empty();
                }
                String type = row.getString(1);
                return Optional.of(new ArcStateRecord(type, decodeArcState(type, row.getString(2)),
                        row.getInt(3), expires, row.getLong(5)));
            }
        } catch (SQLException error) { throw new IllegalStateException("Could not read ArcSys state", error); }
    }

    synchronized int cleanupExpiredArcState(long now, int limit) {
        try (PreparedStatement statement = connection.prepareStatement("""
                DELETE FROM arc_state WHERE rowid IN (
                  SELECT rowid FROM arc_state WHERE expires_at IS NOT NULL AND expires_at<=? LIMIT ?
                )""")) {
            statement.setLong(1, now); statement.setInt(2, Math.max(1, Math.min(limit, 10_000)));
            return statement.executeUpdate();
        } catch (SQLException error) { throw new IllegalStateException("Could not clean ArcSys state", error); }
    }

    synchronized int eraseArcStateOwner(UUID ownerId) {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM arc_state WHERE owner_uuid=?")) {
            statement.setString(1, ownerId.toString()); return statement.executeUpdate();
        } catch (SQLException error) { throw new IllegalStateException("Could not erase ArcSys player state", error); }
    }

    private void deleteArcState(UUID ownerId, UUID spellId, String key, String scope) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM arc_state WHERE owner_uuid=? AND spell_uuid=? AND state_key=? AND scope=?")) {
            statement.setString(1, ownerId.toString()); statement.setString(2, spellId.toString());
            statement.setString(3, key); statement.setString(4, scope); statement.executeUpdate();
        }
    }

    private static String arcStateType(Object value) {
        if (value instanceof Boolean) return "BOOL";
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) return "INT";
        if (value instanceof Float || value instanceof Double) return "FLOAT";
        if (value instanceof String text && text.length() <= 2_048) return "STRING";
        throw new IllegalArgumentException("unsupported persistent state type");
    }

    private Object decodeArcState(String type, String json) {
        return switch (type) {
            case "BOOL" -> gson.fromJson(json, Boolean.class);
            case "INT" -> gson.fromJson(json, Long.class);
            case "FLOAT" -> gson.fromJson(json, Double.class);
            case "STRING" -> gson.fromJson(json, String.class);
            default -> throw new IllegalStateException("Unknown ArcSys state type");
        };
    }

    private void auditArcDeploy(UUID operationId, UUID spellId, UUID ownerId, long requestedRevision,
                                String resultCode, String sourceHash, long at) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO arc_deploy_audit VALUES(?,?,?,?,?,?,?)")) {
            ps.setString(1, operationId.toString());
            if (spellId == null) ps.setNull(2, Types.VARCHAR); else ps.setString(2, spellId.toString());
            ps.setString(3, ownerId.toString()); ps.setLong(4, requestedRevision); ps.setString(5, resultCode);
            if (sourceHash == null) ps.setNull(6, Types.VARCHAR); else ps.setString(6, sourceHash);
            ps.setLong(7, at); ps.executeUpdate();
        }
    }

    private long count(String table, String column, UUID value) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM " + table + " WHERE " + column + "=?")) {
            ps.setString(1, value.toString()); try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0; }
        } catch (SQLException error) { return -1; }
    }

    @Override public synchronized void close() throws SQLException { connection.close(); }
    record NeutralStoneRecord(UUID instanceId, UUID ownerId, Circuit circuit, int usesRemaining, String issuer, long issuedAt) { }
    record StoreFragmentResult(boolean stored, int count, String code) { }
    record ArcSpellSummary(UUID spellId, String name, long revision, boolean enabled, long updatedAt) { }
    record ArcSpellRevision(UUID spellId, String name, long revision, boolean enabled, String source,
                            String sourceHash, String capabilities, String requirements, long createdAt) { }
    record ArcDeployAudit(UUID spellId, long requestedRevision, String resultCode, String sourceHash, long createdAt) { }
    record ArcStateRecord(String type, Object value, int schemaVersion, Long expiresAt, long updatedAt) { }
    record ArcCoreBinding(UUID bindingId, UUID ownerId, UUID circuitId, UUID nodeId, UUID fragmentInstanceId,
                          UUID spellId, Long pinnedRevision, String mode, int schemaVersion,
                          long createdAt, long updatedAt) {
        ArcCoreBinding {
            mode = Objects.requireNonNullElse(mode, "PINNED").toUpperCase(Locale.ROOT);
            if (!mode.equals("PINNED") && !mode.equals("LATEST")) throw new IllegalArgumentException("binding mode");
            if (mode.equals("PINNED") && (pinnedRevision == null || pinnedRevision < 1)) throw new IllegalArgumentException("pinned revision");
            if (mode.equals("LATEST")) pinnedRevision = null;
        }
    }
    static final class OptimisticConflict extends RuntimeException { final long revision; OptimisticConflict(long revision) { this.revision = revision; } }
    static final class FragmentUnavailable extends RuntimeException { final UUID instanceId; FragmentUnavailable(UUID instanceId) { this.instanceId = instanceId; } }
    static final class FragmentStorageFull extends RuntimeException {
        final String fragmentId;
        FragmentStorageFull(String fragmentId) { this.fragmentId = fragmentId; }
    }
    static final class OwnershipMismatch extends RuntimeException { }
}
