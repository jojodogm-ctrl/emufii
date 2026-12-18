namespace melonDS::Platform {
void MP_Begin(void* ud) {
    radio::Turn call(ud, radio::Begin);
    MPInterface::Get().Begin(((InstCtx*)ud)->instanceId);
}
void MP_End(void* ud) {
    radio::Turn call(ud, radio::End);
    MPInterface::Get().End(((InstCtx*)ud)->instanceId);
}
int MP_SendPacket(u8* d, int n, u64 ts, void* ud) {
    radio::Turn call(ud, radio::SendPacket);
    int r = MPInterface::Get().SendPacket(((InstCtx*)ud)->instanceId, d, n, ts);
    call.payload(d, r);
    call.result = r;
    return r;
}
int MP_RecvPacket(u8* d, u64* ts, void* ud) {
    radio::Turn call(ud, radio::RecvPacket);
    int r = MPInterface::Get().RecvPacket(((InstCtx*)ud)->instanceId, d, ts);
    call.result = r;
    return r;
}
int MP_SendCmd(u8* d, int n, u64 ts, void* ud) {
    radio::Turn call(ud, radio::SendCmd);
    int r = MPInterface::Get().SendCmd(((InstCtx*)ud)->instanceId, d, n, ts);
    call.payload(d, r);
    call.result = r;
    return r;
}
int MP_SendReply(u8* d, int n, u64 ts, u16 aid, void* ud) {
    radio::Turn call(ud, radio::SendReply);
    int r = MPInterface::Get().SendReply(((InstCtx*)ud)->instanceId, d, n, ts, aid);
    call.payload(d, r);
    call.result = r;
    return r;
}
int MP_SendAck(u8* d, int n, u64 ts, void* ud) {
    radio::Turn call(ud, radio::SendAck);
    int r = MPInterface::Get().SendAck(((InstCtx*)ud)->instanceId, d, n, ts);
    call.payload(d, r);
    call.result = r;
    return r;
}
int MP_RecvHostPacket(u8* d, u64* ts, void* ud) {
    radio::Turn call(ud, radio::RecvHostPacket);
    int r = MPInterface::Get().RecvHostPacket(((InstCtx*)ud)->instanceId, d, ts);
    call.result = r;
    return r;
}
u16 MP_RecvReplies(u8* d, u64 ts, u16 aidmask, void* ud) {
    radio::Turn call(ud, radio::RecvReplies);
    u16 r = MPInterface::Get().RecvReplies(((InstCtx*)ud)->instanceId, d, ts, aidmask);
    call.result = r;
    return r;
}
int Net_SendPacket(u8*, int, void*) { return 0; } int Net_RecvPacket(u8*, void*) { return 0; }
void Camera_Start(int, void*) {} void Camera_Stop(int, void*) {} void Camera_CaptureFrame(int, u32*, int, int, bool, void*) {}
void Addon_RumbleStart(u32, void*) {} void Addon_RumbleStop(void*) {}
}
