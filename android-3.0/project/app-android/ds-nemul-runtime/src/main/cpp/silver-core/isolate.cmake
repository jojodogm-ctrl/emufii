# The verified source has process-wide debug counters in the hot console loops.
file(MAKE_DIRECTORY "${CMAKE_CURRENT_BINARY_DIR}/private-core")
foreach(unit ARM NDS Wifi GPU2D_Soft)
    set(original "${engine}/src/${unit}.cpp")
    file(READ "${original}" code)
    if(unit STREQUAL "ARM")
        string(REPLACE "if (g_jitLiveOn && !IRQ)" "if constexpr (false)" code "${code}")
        string(REPLACE "if (g_jitLive7On && !IRQ)" "if constexpr (false)" code "${code}")
        function(silver_specialize_interpreter)
            string(FIND "${code}" "void ARMv4::Execute()" v4)
            if(v4 LESS 0)
                message(FATAL_ERROR "Missing ARM7 interpreter")
            endif()
            string(SUBSTRING "${code}" 0 ${v4} arm9)
            string(SUBSTRING "${code}" ${v4} -1 arm7)
            string(REPLACE "ARMInterpreter::" "S5::" arm9 "${arm9}")
            string(REPLACE "ARMInterpreter::" "S4::" arm7 "${arm7}")
            file(READ "${engine}/src/CP15.cpp" merged)
            string(APPEND merged "\n")
            foreach(v 5 4)
                string(APPEND merged "namespace melonDS::S${v} { void A_UNK(ARMv${v}*); }\n")
                foreach(file ARMInterpreter_ALU ARMInterpreter_Branch ARMInterpreter_LoadStore ARMInterpreter)
                    file(READ "${engine}/src/${file}.cpp" part)
                    string(REPLACE "namespace melonDS::ARMInterpreter" "namespace melonDS::S${v}" part "${part}")
                    string(REPLACE "ARM* cpu" "ARMv${v}* cpu" part "${part}")
                    string(REGEX REPLACE "cpu->(AddCycles_C[A-Z]*|Data(Read|Write)[0-9]+S?|JumpTo)\\("
                        "cpu->ARMv${v}::\\1(" part "${part}")
                    string(APPEND merged "${part}\n")
                    string(REGEX MATCHALL "#define [a-zA-Z0-9_]+" defs "${part}")
                    foreach(def IN LISTS defs)
                        string(REPLACE "#define " "#undef " undef "${def}")
                        string(APPEND merged "${undef}\n")
                    endforeach()
                endforeach()
            endforeach()
            string(APPEND merged "${arm9}${arm7}")
            string(SHA256 actual "${merged}")
            if(NOT actual STREQUAL "b502f0fbd0dd22a37e66c49326030fb81a9c2a006522b0ecc976f994623c3cbb")
                message(FATAL_ERROR "Unexpected specialized interpreter source")
            endif()
            if(TARGET core)
                set_source_files_properties("${engine}/src/CP15.cpp" TARGET_DIRECTORY core PROPERTIES HEADER_FILE_ONLY TRUE)
            endif()
            set(code "${merged}" PARENT_SCOPE)
        endfunction()
        silver_specialize_interpreter()
    elseif(unit STREQUAL "NDS")
        string(REPLACE "u32 g_evRunFrames =" "static thread_local u32 g_evRunFrames =" code "${code}")
        string(REPLACE "u32 g_evStallA =" "static thread_local u32 g_evStallA =" code "${code}")
        string(REPLACE "if (g_ptHookArmed) ptHookCheck(" "if constexpr (false) ptHookCheck(" code "${code}")
        string(REPLACE "        wbMark(addr);" "" code "${code}")
    elseif(unit STREQUAL "GPU2D_Soft")
        string(REPLACE [=[(dispCnt & 0x1000) && NumSprites[CurUnit->Num]]=] [=[(dispCnt & 0x1000) && (NumSprites[CurUnit->Num] & (0x100u << i))]=] code "${code}")
        string(REPLACE [=[NumSprites[CurUnit->Num]++;]=] [=[NumSprites[CurUnit->Num]++;
                NumSprites[CurUnit->Num] |= 0x100u << priority;]=] code "${code}")
        string(REPLACE [=[    for (int bgnum = 0x0C00; bgnum >= 0x0000; bgnum -= 0x0400)
    {
        for (int sprnum = 127; sprnum >= 0; sprnum--)
        {
            u16* attrib = &oam[sprnum*4];

            if ((attrib[2] & 0x0C00) != bgnum)
                continue;
]=] [=[    // Preserve descending OAM order within a priority. Vertical mosaic changes
    // the sample row, never the scanline used to test sprite visibility.
    u8 visible[4][128];
    u32 count[4] = {};
    for (int num = 127; num >= 0; num--)
    {
        const u16* obj = &oam[num*4];
        const u32 transform = obj[0] & 0x0300;
        if (transform == 0x0200) continue;
        const u32 size = (obj[0] >> 14) | ((obj[1] & 0xC000) >> 12);
        const u32 height = spriteheight[size] << (transform == 0x0300);
        if (((line - obj[0]) & 0xFF) >= height) continue;

        const u32 priority = (obj[2] >> 10) & 3;
        visible[priority][count[priority]++] = num;
    }

    for (int priority = 3; priority >= 0; priority--)
    {
        for (u32 j = 0; j < count[priority]; j++)
        {
            const u32 sprnum = visible[priority][j];
            u16* attrib = &oam[sprnum*4];
]=] code "${code}")
        string(REPLACE [=[                if (((line - ypos) & 0xFF) >= (u32)height)
                    continue;
]=] [=[]=] code "${code}")
        string(REPLACE [=[                if (((line - ypos) & 0xFF) >= (u32)boundheight)
                    continue;
]=] [=[]=] code "${code}")
        string(REPLACE [=[                if (attrib[0] & 0x0200)
                    continue;

]=] [=[]=] code "${code}")
        string(REPLACE [=[        for (int i = 0; i < 256; i++)
        {
            u32 val1 = BGOBJLine[i];
            u32 val2 = BGOBJLine[256+i];

            BGOBJLine[i] = ColorComposite(i, val1, val2);
        }]=] [=[        // With no targets, even translucent sprites and 3D pixels keep the top color.
        if (CurUnit->BlendCnt != 0)
        {
            for (int i = 0; i < 256; i++)
                BGOBJLine[i] = ColorComposite(i, BGOBJLine[i], BGOBJLine[256+i]);
        }]=] code "${code}")
        string(REPLACE [=[#include "GPU2D_Soft.h"]=] [=[#include "GPU2D_Soft.h"
#include <cstring>]=] code "${code}")
        set(anchor "\n        yshift -= 3;\n\n")
        string(FIND "${code}" "${anchor}" start)
        string(LENGTH "${anchor}" size)
        math(EXPR start "${start} + ${size}")
        string(SUBSTRING "${code}" ${start} -1 tail)
        string(FIND "${tail}" "\n    }\n\n    CurUnit->BGXRefInternal" size)
        string(SUBSTRING "${tail}" 0 ${size} loop)
        string(REGEX REPLACE "\n([^\n])" "\n    \\1" fallback "${loop}")
        set(rows [=[        if (!mosaic && rotA == 0x100 && rotC == 0 && !(CurUnit->DispCnt & 0xE000))
        {
            // With unit horizontal steps, each eight-pixel span stays on one tile row.
            const u32 mapY = ((rotY & coordmask) >> 11) << yshift;
            const u32 py = (u32(rotY) >> 8) & 7;
            u32 x = u32(rotX) & ~0x7FFu;
            const int offset = (u32(rotX) >> 8) & 7;
            for (int i = -offset; i < 256; i += 8, x += 0x800)
            {
                if ((x | u32(rotY)) & overflowmask) continue;

                const u32 index = mapY + ((x & coordmask) >> 11);
                u16 tile;
                std::memcpy(&tile, &bgvram[(tilemapaddr + index * 2) & bgvrammask], sizeof(tile));
                const u32 row = (tile & 0x0800) ? 7 - py : py;
                const u32 address = tilesetaddr + ((tile & 0x03FF) << 6) + (row << 3);
                const u8* pixels = &bgvram[address & bgvrammask];
                u64 packed;
                std::memcpy(&packed, pixels, sizeof(packed));
                if (!packed) continue;

                const u16* colors = extpal ? CurUnit->GetBGExtPal(bgnum, tile >> 12) : pal;
                const int flip = (tile & 0x0400) ? 7 : 0;
                const int stop = (i <= 248) ? 8 : 256 - i;
                for (int j = (i < 0) ? -i : 0; j < stop; j++)
                {
                    const u8 pixel = pixels[j ^ flip];
                    if (pixel)
                        drawPixel(&BGOBJLine[i+j], colors[pixel], 0x01000000 << bgnum);
                }
            }
        }
        else
        {
]=])
        string(REPLACE "${loop}" "${rows}    ${fallback}\n        }" code "${code}")
        string(SHA256 actual "${code}")
        if(NOT actual STREQUAL "16891751793ef43ec3bd70a7f221b82e8b8e95cc98f4bdbcec55134b5051216f")
            message(FATAL_ERROR "Unexpected 2D renderer source")
        endif()
        string(REPLACE [=[namespace melonDS]=] [=[extern const void* silverDisplayGpu;

namespace melonDS]=] code "${code}")
        string(REPLACE [=[    : Renderer2D(), GPU(gpu)]=] [=[    : Renderer2D(), GPU(gpu), BGOBJLine{}, WindowMask{}, OBJLine{}, OBJWindow{}, NumSprites{}]=] code "${code}")
        string(REPLACE [=[    u32 dispmode = CurUnit->DispCnt >> 16;]=] [=[    if (silverDisplayGpu && silverDisplayGpu != &GPU && !GPU.GPU2D_A.CaptureLatch &&
        !GPU.GPU3D.IsRendererAccelerated())
    {
        u32 display = CurUnit->DispCnt;
        if (!(display & (1u << 7)))
        {
            if (display & 0xE000)
                CurUnit->CalculateWindowMask(line, WindowMask, OBJWindow[CurUnit->Num]);
            ApplySpriteMosaicX();

            u32 mode = display & 7;
            auto affine = [this](int i) {
                CurUnit->BGXRefInternal[i] += CurUnit->BGRotB[i];
                CurUnit->BGYRefInternal[i] += CurUnit->BGRotD[i];
            };
            if ((display & 0x0400) && (mode == 2 || (mode >= 4 && mode <= 6))) affine(0);
            if ((display & 0x0800) && mode >= 1 && mode <= 5) affine(1);
            if (CurUnit->BGMosaicY >= CurUnit->BGMosaicYMax)
            {
                CurUnit->BGMosaicY = 0;
                CurUnit->BGMosaicYMax = CurUnit->BGMosaicSize[1];
            }
            else
                CurUnit->BGMosaicY++;
        }
        CurUnit->UpdateMosaicCounters(line);
        return;
    }

    u32 dispmode = CurUnit->DispCnt >> 16;]=] code "${code}")
        string(REPLACE [=[                if (blendCnt & target2)
                {
                    eva = CurUnit->EVA;]=] [=[                if (flag1 != 0x20 && (blendCnt & target2))
                {
                    eva = CurUnit->EVA;]=] code "${code}")
        string(REPLACE [=[    if (!(CurUnit->DispCnt & 0x1000)) return;]=] [=[    if (!(CurUnit->DispCnt & 0x1000)) return;
    if (CurUnit->Num && !GPU.GPU2D_A.CaptureLatch && silverDisplayGpu && silverDisplayGpu != &GPU &&
        !GPU.GPU3D.IsRendererAccelerated()) return;]=] code "${code}")
        string(SHA256 actual "${code}")
        if(NOT actual STREQUAL "43bd6eb9ade6c688b1a88f5770201fca4fe6b15f7d87c0a0319cd1add3a9e42f")
            message(FATAL_ERROR "Unexpected local display renderer")
        endif()
    else()
        foreach(first g_mpOk g_deauthTx g_mpRetryMax)
            string(REPLACE "static unsigned ${first} =" "static thread_local unsigned ${first} =" code "${code}")
        endforeach()
        foreach(first g_lastDeauthPC g_lastDeauthFrameAddr g_lastDeauthReason g_lastArmPC g_lastArmLR)
            string(REPLACE "unsigned ${first} =" "static thread_local unsigned ${first} =" code "${code}")
        endforeach()
    endif()
    set(derived "${CMAKE_CURRENT_BINARY_DIR}/private-core/${unit}.cpp")
    file(WRITE "${derived}" "${code}")
    if(TARGET core)
        set_source_files_properties("${original}" TARGET_DIRECTORY core PROPERTIES HEADER_FILE_ONLY TRUE)
        set_source_files_properties("${derived}" TARGET_DIRECTORY core PROPERTIES INCLUDE_DIRECTORIES "${engine}/src")
        target_sources(core PRIVATE "${derived}")
    endif()
endforeach()
