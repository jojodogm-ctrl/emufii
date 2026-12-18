import { createHash, timingSafeEqual } from "node:crypto";
import { readFileSync, writeFileSync, renameSync, mkdirSync, statSync, existsSync } from "node:fs";
import { dirname, isAbsolute, resolve, relative } from "node:path";
import { fileURLToPath } from "node:url";

export const DS_PROTOCOL = "emufii-ds-session-v1";
export const SILVER_PROTOCOL = "emufii-silver-udp-v2.2";
const HASH = /^[0-9a-f]{64}$/;
const ID = /^[A-Za-z0-9_.:-]{1,128}$/;
export const SDK_ADAPTERS = Object.freeze(["auto","sdk300-dev","sm64-dev","sdk400-dev","sdk320-dev","sdk402-dev","jus-rf","mph-dev"]);
const TEST_ORIGIN_SHA256 = "789609b3a001aa74a2c061547f0421ff1f1f21a0666ab152d124a3e42a87a744";
const FRIEND = /^[0-9A-HJKMNP-TV-Z]{12}$/;
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const digest = value => createHash("sha256").update(value).digest("hex");
const fields = (value, required, optional = []) => value && typeof value === "object" && !Array.isArray(value) &&
    required.every(key => Object.hasOwn(value, key)) && Object.keys(value).every(key => [...required, ...optional].includes(key));
export class DsError extends Error {
    constructor(status, code) { super(code); this.status = status; this.code = code; }
}
const requireDs = (condition, status, code) => { if (!condition) throw new DsError(status, code); };
export const isDs = session => session.transport === "ds-hle" || session.transport === "ds-local";
export const tokenHash = digest;
export const hashMatches = (candidate, expected) => typeof candidate === "string" && candidate.length <= 4096 &&
    typeof expected === "string" && HASH.test(expected) && timingSafeEqual(Buffer.from(digest(candidate)), Buffer.from(expected));
export const isTestCoordinator = origin => hashMatches(origin, TEST_ORIGIN_SHA256);

export function validProfileIdentity(id, key) {
    if (!FRIEND.test(id ?? "") || !HASH.test(key ?? "")) return false;
    const sum = [...id.slice(0, 11)].reduce((total, symbol, i) => total + ALPHABET.indexOf(symbol) * (i + 1), 0);
    return ALPHABET[sum % 32] === id[11];
}

export function silverLeaseMembers(s, live) {
    if (!s.silverSeats?.size) return [];
    const peers = live.filter(m => m.runtimeCapability && s.silverSeats.get(m.seat) === m.id);
    if (peers.length === s.silverSeats.size) return peers;
    // Keep the seat reservations so a heartbeat cannot reissue an expired round.
    for (const m of s.members.values()) delete m.runtimeCapability;
    return null;
}

export function validateRegistry(registry) {
    requireDs(registry?.schema === 1 && registry.protocol === DS_PROTOCOL && Array.isArray(registry.profiles) &&
        registry.silver && typeof registry.silver.available === "boolean", 500, "ds_registry_invalid");
    for (const p of registry.profiles) requireDs(ID.test(p.gameId ?? "") && ID.test(p.profileId ?? "") &&
        HASH.test(p.romSha256 ?? "") && HASH.test(p.profileFingerprint ?? "") && ID.test(p.runtimeVersion ?? "") &&
        Array.isArray(p.players) && p.players.length > 0 && p.players.every(n => Number.isInteger(n) && n >= 2 && n <= 8),
    500, "ds_registry_invalid");
    for (const p of registry.profiles) requireDs(
        (p.sdkAdapter === undefined || SDK_ADAPTERS.includes(p.sdkAdapter)) &&
        (p.guestBoot === undefined || ["cartridge", "download-play"].includes(p.guestBoot)) &&
        (p.romBytes === undefined || Number.isSafeInteger(p.romBytes) && p.romBytes >= 512 && p.romBytes <= 536870912) &&
        (p.betaOnly === undefined || typeof p.betaOnly === "boolean") &&
        (p.availableForLaunch === undefined || typeof p.availableForLaunch === "boolean") &&
        p.gameId !== "mpds" && p.pipelineByPlayers === undefined &&
        (!p.betaOnly || p.gameId !== "experimental" || p.sdkAdapter !== undefined && p.guestBoot !== undefined && p.romBytes !== undefined),
    500, "ds_registry_invalid");
    const launchModes = registry.profiles.map(p => [p.romSha256, p.guestBoot ?? "cartridge"].join(":"));
    requireDs(new Set(launchModes).size === launchModes.length, 500, "ds_registry_invalid");
    const { silver } = registry;
    requireDs(!silver.available || silver.protocol === DS_PROTOCOL && silver.wireProtocol === SILVER_PROTOCOL &&
        silver.maxPlayers === 4 && typeof silver.runtimeSha256 === "string" && HASH.test(silver.runtimeSha256) &&
        silver.runtimeVersion === "android-nemul-" + silver.runtimeSha256.slice(0, 16),
    500, "ds_registry_invalid");
    return registry;
}

export function findGoldProfile(registry, ds) {
    return registry?.profiles.find(p => ["gameId", "profileId", "romSha256", "profileFingerprint", "runtimeVersion"]
        .every(key => p[key] === ds[key]) && p.players.includes(ds.players));
}

export function parseDsRequest(body, registry, { betaEnabled = false } = {}) {
    const transport = body.transport ?? "wireguard";
    requireDs(["wireguard", "ds-hle", "ds-local"].includes(transport), 400, "invalid_transport");
    if (transport === "wireguard") {
        requireDs(body.ds === undefined, 400, "ds_transport_mismatch");
        return { transport, ds: null };
    }
    const ds = body.ds;
    requireDs(fields(ds, ["mode", "protocol", "runtimeVersion", "players", "gameId", "romSha256", "instanceCount"],
        ["profileId", "profileFingerprint", "sdkAdapter", "guestBoot", "romBytes"]), 400, "invalid_ds_fields");
    requireDs(ds.protocol === DS_PROTOCOL && ID.test(ds.runtimeVersion ?? "") && ID.test(ds.gameId ?? "") &&
        typeof ds.romSha256 === "string" && HASH.test(ds.romSha256) && Number.isInteger(ds.players) && ds.players >= 2 && ds.players <= 8,
    400, "invalid_ds_descriptor");
    requireDs(body.console === "nds" && validProfileIdentity(body.host_id, body.key), 400, "ds_host_identity_required");
    if (transport === "ds-hle") {
        requireDs(ds.mode === "gold" && ds.instanceCount === 1 && ID.test(ds.profileId ?? "") && HASH.test(ds.profileFingerprint ?? ""),
        400, "invalid_gold_descriptor");
        const profile = findGoldProfile(registry, ds);
        requireDs(profile, 409, "ds_profile_not_reviewed");
        requireDs(profile.availableForLaunch !== false, 409, "ds_profile_not_implemented");
        requireDs(!profile.betaOnly || betaEnabled, 409, "ds_beta_test_only");
        for (const field of ["sdkAdapter", "guestBoot", "romBytes"]) {
            requireDs(ds[field] === undefined || ds[field] === profile[field], 409, "ds_profile_policy_mismatch");
        }
        return { transport, ds: Object.freeze({ ...ds,
            ...Object.fromEntries(["sdkAdapter", "guestBoot", "romBytes"].filter(key => profile[key] !== undefined).map(key => [key, profile[key]])) }) };
    } else {
        requireDs(ds.mode === "silver" && ds.instanceCount === ds.players && ds.gameId === "nds-" + ds.romSha256.slice(0, 16) &&
            fields(ds, ["mode", "protocol", "runtimeVersion", "players", "gameId", "romSha256", "instanceCount"]),
        400, "invalid_silver_descriptor");
        requireDs(registry.silver.available && registry.silver.wireProtocol === SILVER_PROTOCOL &&
            ds.players <= registry.silver.maxPlayers && ds.runtimeVersion === registry.silver.runtimeVersion,
        409, "ds_silver_runtime_unavailable");
        requireDs(betaEnabled || !registry.profiles.some(p => p.romSha256 === ds.romSha256 && p.availableForLaunch !== false),
        409, "ds_hle_only");
    }
    return { transport, ds: Object.freeze({ ...ds }) };
}

function publicEndpoint(value, scheme, label) {
    requireDs(typeof value === "string", 500, "ds_service_invalid");
    let url; try { url = new URL(value); } catch { throw new DsError(500, "ds_service_invalid"); }
    requireDs(url.protocol === `${scheme}:` && !url.username && !url.password && !url.search && !url.hash &&
        url.hostname && value === url.href.replace(/\/$/, ""), 500, `ds_${label}_invalid`);
    return value;
}
export function validateServices(raw = {}) {
    requireDs(fields(raw, [], ["gold", "silver"]), 500, "ds_service_invalid");
    const result = {};
    for (const mode of ["gold", "silver"]) {
        const service = raw[mode]; if (!service) continue;
        requireDs(fields(service, mode === "gold" ? ["directoryUrl", "gatewayUrl", "relayKind", "relayAddress", "relayPort", "protocol"] :
            ["relayKind", "relayAddress", "relayPort", "protocol"], ["sourceRevision"]),
        500, "ds_service_invalid");
        requireDs(service.protocol === (mode === "gold" ? DS_PROTOCOL : SILVER_PROTOCOL) &&
            service.relayKind === (mode === "gold" ? "nifi2" : "nemul-aesgcm"), 500, "ds_service_protocol_invalid");
        const address = service.relayAddress;
        requireDs(typeof address === "string" && /^(\d{1,3}\.){3}\d{1,3}$/.test(address) && address.split(".").every(n => Number(n) <= 255) &&
            Number(address.split(".")[0]) > 0 && Number(address.split(".")[0]) < 224 && Number.isInteger(service.relayPort) &&
            service.relayPort > 0 && service.relayPort <= 65535, 500, "ds_service_relay_invalid");
        result[mode] = Object.freeze({ ...service, ...(mode === "gold" ? {
            directoryUrl: publicEndpoint(service.directoryUrl, "https", "directory"),
            gatewayUrl: publicEndpoint(service.gatewayUrl, "wss", "gateway") } : {}) });
    }
    return Object.freeze(result);
}
export function dsRuntime(session, services) {
    if (!isDs(session)) return null;
    const service = services[session.ds.mode];
    return { ...session.ds, availability: service ? "configured" : "unconfigured", ready: false,
        ...(service ? { service: { ...service } } : {}) };
}

export function loadDsConfiguration(env = process.env) {
    const path = env.DS_RUNTIME_REGISTRY || new URL("./ds-runtime-profiles.json", import.meta.url);
    requireDs(!env.DS_RUNTIME_REGISTRY || existsSync(path), 500, "ds_registry_missing");
    const registry = validateRegistry(existsSync(path) ? JSON.parse(readFileSync(path, "utf8")) : {schema:1,protocol:DS_PROTOCOL,profiles:[],silver:{available:false}});
    const services = validateServices(env.DS_SERVICES_FILE ? JSON.parse(readFileSync(env.DS_SERVICES_FILE, "utf8")) : {});
    const betaEnabled = env.EMUFII_TEST === "1" && services.gold && isTestCoordinator(new URL(services.gold.directoryUrl).origin);
    return { registry, services, betaEnabled: !!betaEnabled };
}

/** DS-only recovery. ROMs, game state, profile keys and raw Bearers are never stored. */
export function createDsStore(filename, { now = Date.now, repository = resolve(fileURLToPath(new URL("..", import.meta.url))) } = {}) {
    if (!filename) return { load: () => [], save: () => {} };
    requireDs(isAbsolute(filename), 500, "ds_store_absolute_path_required");
    const rel = relative(repository, filename);
    requireDs(rel.startsWith("..") || isAbsolute(rel), 500, "ds_store_outside_source_required");
    const parent = dirname(filename);
    mkdirSync(parent, { recursive: true, mode: 0o700 });
    const secure = path => { const stat = statSync(path); requireDs(stat.isFile() && stat.size <= 4 * 1024 * 1024 &&
        (process.platform === "win32" || (stat.mode & 0o077) === 0), 500, "ds_store_permissions"); };
    return {
        load() {
            if (!existsSync(filename)) return [];
            secure(filename);
            const value = JSON.parse(readFileSync(filename, "utf8"));
            requireDs(fields(value, ["schema", "sessions"]) && value.schema === 1 && Array.isArray(value.sessions) && value.sessions.length <= 1000,
            500, "ds_store_invalid");
            return value.sessions.filter(s => s.createdAt + 6 * 60 * 60 * 1000 > now()).map(s => {
                requireDs(typeof s.code === "string" && /^[A-Z0-9-]{3,16}$/.test(s.code) && isDs(s) && s.ds && HASH.test(s.ownerHash ?? "") &&
                    Number.isSafeInteger(s.createdAt) && validProfileIdentity(s.host_id, "0".repeat(64)) && Array.isArray(s.members) &&
                    /^[0-9a-f]{32}$/.test(s.sessionId ?? "") && /^[A-F0-9]{15}$/.test(s.routingTag ?? "") &&
                    s.members.length <= 8 && s.members.every(m => FRIEND.test(m.id ?? "") && HASH.test(m.tokenHash ?? "") &&
                        Number.isSafeInteger(m.lastSeen) && Number.isInteger(m.seat) && m.seat >= 1 && m.seat <= s.ds.players),
                500, "ds_store_invalid");
                return { ...s, subnet: null, host_ip: null, port: null, room: null, remoteRoom: null, wantsRoom: false,
                    private: s.private === true, host_ready: false, peers: new Map(),
                    members: new Map(s.members.map(m => { delete m.runtimeCapability; return [m.id, m]; })) };
            });
        },
        save(sessions) {
            // A coordinator restart must never issue a second capability for a started round.
            const pending = [...sessions.values()].filter(s => isDs(s) && !s.silverSeats?.size);
            const value = { schema: 1, sessions: pending.map(s => ({
                code: s.code, transport: s.transport, ds: s.ds, host_id: s.host_id, host_name: s.host_name,
                sessionId: s.sessionId, routingTag: s.routingTag,
                rom_title_id: s.rom_title_id, rom_title: s.rom_title, emulator_version: s.emulator_version,
                private: s.private, createdAt: s.createdAt, ownerHash: s.ownerHash ?? digest(s.token),
                members: [...s.members.values()].map(m => ({ id: m.id, handle: m.handle, name: m.name, seat: m.seat,
                    joinedAt: m.joinedAt, lastSeen: m.lastSeen, rttMs: m.rttMs,
                    tokenHash: m.tokenHash ?? digest(m.token) }))
            })) };
            const temp = `${filename}.tmp`;
            writeFileSync(temp, JSON.stringify(value), { mode: 0o600, flag: "w" }); secure(temp); renameSync(temp, filename);
        }
    };
}

/** Persisted DS sessions at startup: those the current registry still accepts are kept; the others (a SILVER
 * session from a previous engine pin, a profile withdrawn since) are dropped with a log line. Before 2026-11-11
 * one stale session threw at module load and crash-looped the whole coordinator on TEST. */
export function restoreDsSessions(stored, validate, log = console) {
    const kept = [], dropped = [];
    for (const session of stored) {
        try { validate(session); kept.push(session); }
        catch (error) {
            dropped.push(session.code);
            log.warn(`[ds] dropped persisted session ${session.code} (${error?.code ?? error?.message ?? "invalid"})`);
        }
    }
    return { kept, dropped };
}
