const NINTENDO_HOST = /(?:^|[^a-z0-9-])(?:nintendo\.(?:[a-z]{2,3}\.)?[a-z]{2,3}|nintendowifi\.net|nintendoswitch\.com|nintendo-europe\.com|nintendo\.link|ninten\.do|nintendo\.co\.jp)(?=$|[^a-z0-9.-])/i;
const STEAM_GRID_DB_HOST = /(?:^|[^a-z0-9-])steamgriddb\.com(?=$|[^a-z0-9.-])/i;

const LAUNCH_BOX_HOST = /(?:^|[^a-z0-9-])launchbox-app\.com(?=$|[^a-z0-9.-])/i;
const GAME_TDB_HOST = /(?:^|[^a-z0-9-])gametdb\.com(?=$|[^a-z0-9.-])/i;
const launchBoxKey = (key) => key.includes(":lb:");
const titleAlias = (key) => key.includes(":name:");

function hasHost(value, hostPattern) {
    if (typeof value !== "string") return false;
    if (hostPattern.test(value)) return true;
    try {
        return hostPattern.test(decodeURIComponent(value));
    } catch {
        return false;
    }
}

export const isNintendoSource = (value) => hasHost(value, NINTENDO_HOST);
const isLaunchBoxSource = (value) => hasHost(value, LAUNCH_BOX_HOST);
const isRestrictedArtSource = (value) => isNintendoSource(value) || hasHost(value, STEAM_GRID_DB_HOST) || isLaunchBoxSource(value) || hasHost(value, GAME_TDB_HOST);

export function isNintendoRecord(record) {
    return record?.provider === "nintendo" || record?.source?.provider === "nintendo" ||
        [record?.url, record?.pageUrl, record?.original, record?.archived, record?.source?.pageUrl].some(isNintendoSource);
}

function isLaunchBoxRecord(record) {
    return record?.provider === "launchbox" || record?.source?.provider === "launchbox" ||
        [record?.url, record?.pageUrl, record?.source?.pageUrl].some(isLaunchBoxSource);
}

export function permittedArtRecord(record) {
    return !isNintendoRecord(record) && !isLaunchBoxRecord(record) && record?.provider !== "gametdb" && record?.source?.provider !== "gametdb" &&
        record?.provider !== "steamgriddb" && record?.source?.provider !== "steamgriddb" &&
        ![record?.url, record?.pageUrl, record?.original, record?.archived, record?.source?.pageUrl].some(isRestrictedArtSource);
}

export function sanitizeArtIndex(data) {
    const index = { ...data };
    if (isRestrictedArtSource(index.source)) delete index.source;
    return { ...index, games: data.games.map((game) => {
        const clean = Object.fromEntries(Object.entries(game).filter(([, value]) => !isRestrictedArtSource(value)));
        if (game.candidates) {
            clean.candidates = Object.fromEntries(Object.entries(game.candidates)
                .map(([slot, records]) => [slot, records.filter(permittedArtRecord)])
                .filter(([, records]) => records.length));
        }
        if (game.manuals) clean.manuals = game.manuals.filter(permittedArtRecord);
        return clean;
    }) };
}

export function sanitizeBundledCatalogue(data) {
    const games = data.games.flatMap((game) => {
        const records = [...Object.values(game.candidates ?? {}).flat(), ...(game.manuals ?? [])];
        const fromLaunchBox = records.some(isLaunchBoxRecord) || isLaunchBoxSource(data.source);
        const legacyTitleIndex = game.keys.some(launchBoxKey) || fromLaunchBox &&
            (game.keys.every(titleAlias) || game.keys.some((key) => key.startsWith("wiiu:name:")));
        const keys = legacyTitleIndex ? game.keys.filter((key) => !launchBoxKey(key) && !titleAlias(key)) : game.keys;
        return keys.length ? [{ ...game, keys }] : [];
    });
    const clean = sanitizeArtIndex({ ...data, games });
    return { ...clean, games: clean.games.filter((game) => Object.keys(game.candidates ?? {}).length || game.manuals?.length) };
}

export function sanitizeReleaseIndex(data) {
    return { ...data, games: data.games.map((game) => ({
        ...game,
        releases: game.releases.map((release) => ({ ...release, assets: release.assets.filter(permittedArtRecord) })),
    })) };
}

export function sanitizeManualCatalogue(data) {
    return { ...data, sources: data.sources.filter((source) => !isNintendoRecord(source)),
        manuals: data.manuals.filter((manual) => !isNintendoRecord(manual)) };
}

export function sanitizeMetaIndex(data) {
    return { ...data, games: data.games.map((game) => {
        if (!game.release_sources) return game;
        const clean = { ...game };
        const sources = Object.fromEntries(Object.entries(game.release_sources).filter(([, url]) => !isNintendoSource(url)));
        if (Object.keys(sources).length) clean.release_sources = sources;
        else delete clean.release_sources;
        return clean;
    }) };
}
