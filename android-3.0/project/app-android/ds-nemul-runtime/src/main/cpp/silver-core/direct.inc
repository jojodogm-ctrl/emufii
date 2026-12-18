static void boot(const u8* src, size_t srclen) {
    for (int k = 0; k < g_nCon; k++) {
        g_con[k].ctx.instanceId = k; g_con[k].ctx.macId = k + 1; g_active = &g_con[k].ctx;
        NDSArgs args {};
        args.JIT = std::nullopt;
        g_con[k].nds = new NDS(std::move(args), &g_con[k].ctx); NDS::Current = g_con[k].nds;
        g_con[k].nds->SetARM7BIOS(bios_arm7_bin); g_con[k].nds->SetARM9BIOS(bios_arm9_bin);
        {
            Firmware fw(0);
            const char name[] = {'P', char('1' + k), 0};
            const char* nm = name;
            if (nm) {
                char16_t nick[10] = {0}; int nl = 0; for (const char* p = nm; *p && nl < 10; ++p) nick[nl++] = (char16_t)(unsigned char)*p;
                for (auto& ud : fw.GetUserData()) { memcpy(ud.Nickname, nick, sizeof(char16_t) * nl); ud.NameLength = (u8)nl; }
                fw.UpdateChecksums();
            }
            g_con[k].nds->SetFirmware(std::move(fw));
        }
        auto rom = std::make_unique<u8[]>(srclen); memcpy(rom.get(), src, srclen);
        std::optional<NDSCart::NDSCartArgs> cargs = std::nullopt;
        auto cart = NDSCart::ParseROM(std::move(rom), srclen, nullptr, std::move(cargs));
        if (!cart) forbidden("cartridge");
        g_con[k].nds->SetNDSCart(std::move(cart));
        g_con[k].nds->Reset();
        g_con[k].nds->SetupDirectBoot("game"); g_con[k].nds->Start();
        }
    for (int k = 0; k < g_nCon; k++) g_baseFrames[k] = g_con[k].nds->NumFrames;
    for (int k = 1; k < g_nCon; k++) g_con[k].nds->Wifi.SyncClockFrom(g_con[0].nds->Wifi);
    for (int k = 0; k < g_nCon; k++) { g_frames[k] = 0; Platform::MP_Begin(&g_con[k].ctx); }
    for (int k = 0; k < g_nCon; ++k) {
        auto& core = *g_con[k].nds;
        if (core.IsJITEnabled() || core.MainRAMMask != 0x3fffff || !core.IsRunning() ||
            core.IsLoadedARM7BIOSKnownNative() || core.IsLoadedARM9BIOSKnownNative() ||
            core.GetFirmware().IsBootable()) forbidden("boot");
        static_cast<SoftRenderer&>(core.GPU.GetRenderer3D()).SetThreaded(false, core.GPU);
        core.GPU.SetRenderEnabled(true);
        core.RTC.SetDateTime(2026, 1, 1, 0, 0, 0);
    }
}
static void consoleThread(int k) {
    g_active = &g_con[k].ctx; NDS::Current = g_con[k].nds;
    for (uint32_t G = 0; true; ++G) {
        Input in{};
        if (!frames::get(k, G + 1, in)) return;
        g_con[k].nds->SetKeyMask((uint16_t)(~in.keys & 0xFFF));
        if (in.td) g_con[k].nds->TouchScreen(in.tx, in.ty); else g_con[k].nds->ReleaseScreen();
        uint8_t micv = in.mic;
        if (micv != 0) {
            static const int16_t MIC_TBL[32] = {
                     0,  6393, 12539, 18204, 23170, 27245, 30273, 32137,
                 32767, 32137, 30273, 27245, 23170, 18204, 12539,  6393,
                     0, -6393,-12539,-18204,-23170,-27245,-30273,-32137,
                -32767,-32137,-30273,-27245,-23170,-18204,-12539, -6393 };
            static thread_local int16_t mbuf[735];
            uint32_t base = (uint32_t)G * 735u;
            for (int i = 0; i < 735; i++)
                mbuf[i] = (int16_t)(((int)MIC_TBL[(base + (uint32_t)i) & 31] * (int)micv) / 255);
            g_con[k].nds->MicInputFrame(mbuf, 735);
        }
        g_con[k].nds->RunFrame();
        ++g_frames[k];
        {
            int apairs = g_con[k].nds->SPU.GetOutputSize();
            if (apairs > 0) {
                int16_t atmp[2 * 2048 * 2]; if (apairs > 2 * 2048) apairs = 2 * 2048;
                int got = g_con[k].nds->SPU.ReadOutput(atmp, apairs);
                if (k == presentation::owner) presentation::record(atmp, got);
            }
        }
        radio::complete(k);
#ifndef EMUFII_SILVER_COOPERATIVE
        frames::complete(k, G + 1);
#endif
    }
}
