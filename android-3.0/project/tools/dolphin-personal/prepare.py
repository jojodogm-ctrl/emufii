from pathlib import Path
import argparse
import hashlib
import json
import os
import re

ROOT = Path(__file__).resolve().parent
prefix = 'Source/Core/'
ios = prefix + 'Core/IOS/'


def sub(text, pattern, replacement, n=1):
    changed, count = re.subn(pattern, lambda _: replacement, text, flags=re.DOTALL)
    if count != n:
        raise ValueError(f'Unexpected match count {count} for {pattern[:48]}')
    return changed


def rep(text, old, new, n=1):
    return sub(text, re.escape(old), new, n)


def sources(dolphin, app, prepared=False):
    files = {}
    for line in (ROOT / 'inputs.sha256').read_text().splitlines():
        expected, name = line.split()
        if prepared and name.startswith(prefix):
            continue
        path = (dolphin if name.startswith(prefix) else app) / name
        raw = path.read_bytes().replace(b'\r\n', b'\n')
        if hashlib.sha256(raw).hexdigest() != expected:
            raise ValueError('Input changed: ' + name)
        files[name] = raw.decode('utf-8')
    return files


def ios_key(files, out):
    name = ios + 'IOSC.h'
    h = files[name]
    h = sub(h, r'  CertECC GetDeviceCertificate\(\) const;.*?data_size\) const;\n', '')
    h = rep(h, '  void LoadEntries();\n', '')
    h = rep(h, '    void DoState(PointerWrap& p);\n', '')
    h = sub(h, r'  Common::ec::Signature m_console_signature.*?\n};', '  u64 m_player_session = 0;\n};')
    out[name] = h
    out[ios + 'PlayerWiiKey.h'] = (ROOT / 'PlayerWiiKey.h').read_text()
    name = ios + 'IOSC.cpp'
    digest = re.search(r'const uint8_t kCommonKeySha256\[32\] = \{[^}]+\};',
                       files['native/gamemusic/src/wii_keys.cpp'])[0]
    if len(re.findall(r'0x[0-9a-fA-F]{2}', digest)) != 32:
        raise ValueError('Unexpected music digest length')
    s = rep(files[name], '#include "Core/IOS/IOSC.h"', '''#include "Core/IOS/IOSC.h"
#include "Core/IOS/PlayerWiiKey.h"
#include <mbedtls/sha256.h>''')
    s = sub(s, r'namespace\n\{\n#pragma pack\(push, 1\)\n.*?struct BootMiiKeyDump\n'
               r'.*?\n#pragma pack\(pop\)\n\}  // end of anonymous namespace\n\n', '')
    s = sub(s, r'constexpr u32 DEFAULT_KEY_ID.*?(?=const std::map<)', '''bool PlayerWii::MatchesRetail(const PlayerWii::Key& key)
{
  ''' + digest + '''
  std::array<u8, 32> calculated{};
  return mbedtls_sha256_ret(key.bytes.data(), key.bytes.size(), calculated.data(), 0) == 0 &&
         std::memcmp(calculated.data(), kCommonKeySha256, calculated.size()) == 0;
}

''')
    s = rep(s, '  LoadEntries();', '  m_player_session = PlayerWii::Session::Current();')
    s = sub(s, r'void IOSC::LoadEntries\(\).*?(?=IOSC::KeyEntry::KeyEntry\(\))', '')
    s = sub(s, r'// Based off of twintig.*?(?=void IOSC::LoadDefaultEntries)', '')
    s = sub(s, r'  // NOTE: IOS on real hardware.*?(?=  m_key_entries\[HANDLE_CONSOLE_ID\])',
            '  m_key_entries[HANDLE_CONSOLE_KEY] = {TYPE_SECRET_KEY, ObjectSubType::ECC233, {}, 3};\n')
    for handle, count in [('COMMON_KEY', 2), ('SD_KEY', 1), ('NEW_COMMON_KEY', 1)]:
        s = sub(s, r'm_key_entries\[HANDLE_' + handle + r'\] = \{TYPE_SECRET_KEY,.*?3\};',
                'm_key_entries[HANDLE_' + handle + '] = {TYPE_SECRET_KEY, ObjectSubType::AES128, {}, 3};', count)
    s = sub(s, r'    // Retail keyblob.*?    m_ca_id = 1;\n', '')
    s = rep(s, '    m_ms_id = 3;\n    m_ca_id = 2;\n', '')
    s = rep(s, '  // Calculate the ECC shared secret.', '''  if (private_entry->data.size() != 30 || public_entry->data.size() != 60)
    return IOSC_EACCES;

  // Calculate the ECC shared secret.''')
    s = sub(s, r'  if \(entry->data.size\(\) != AES128_KEY_SIZE\).*?  auto key = entry->data.data\(\);',
        '''  PlayerWii::Key local;
  const u8* key = entry->data.data();
  if (key_handle == HANDLE_COMMON_KEY)
  {
    if (m_console_type != ConsoleType::Retail ||
        !PlayerWii::Session::Read(m_player_session, local))
      return IOSC_EACCES;
    key = local.bytes.data();
  }
  else if (key_handle == HANDLE_SD_KEY || key_handle == HANDLE_NEW_COMMON_KEY ||
           entry->data.size() != AES128_KEY_SIZE)
  {
    return IOSC_EACCES;
  }''')
    s = sub(s, r'void IOSC::DoState\(PointerWrap& p\).*?(?=}  // namespace IOS::HLE)',
            'void IOSC::DoState(PointerWrap& p)\n{\n  p.SetMeasureMode();\n}\n')
    if any(x in s for x in ('DEFAULT_PRIVATE_KEY', 'LoadEntries()', 'DEFAULT_SIGNATURE', 'p.Do(data)')):
        raise ValueError('Legacy IOSC path left enabled')
    out[name] = s


def state(files, out):
    name = prefix + 'Core/State.cpp'
    s = '#include "Core/IOS/PlayerWiiKey.h"\n' + files[name]
    for method, result in [('LoadFromBuffer', 'false'), ('SaveToBuffer', '0')]:
        line = next(x for x in s.splitlines() if ' ' + method + '(Core::System&' in x)
        s = rep(s, line + '\n{', line + '''
{
  if (!IOS::HLE::PlayerWii::Session::CanTransferState(system.IsWii(), system.IsMIOS()))
    return ''' + result + ';')
    out[name] = s


def tickets(files, out):
    name = ios + 'ES/Formats.h'
    out[name] = rep(files[name], 'std::array<u8, 16> GetTitleKey(',
                    'std::optional<std::array<u8, 16>> GetTitleKey(', 2)
    name = ios + 'ES/Formats.cpp'
    s = sub(files[name], r'std::array<u8, 16> TicketReader::GetTitleKey\(const HLE::IOSC&.*?(?=  return GetTitleKey\(HLE::IOSC)',
            '''std::optional<std::array<u8, 16>> TicketReader::GetTitleKey(const HLE::IOSC& iosc) const
{
  if (!IsValid() || GetCommonKeyIndex() != 0 || GetConsoleType() != HLE::IOSC::ConsoleType::Retail)
    return std::nullopt;
  std::array<u8, 16> key{};
  u8 iv[16]{};
  std::copy_n(&m_bytes[offsetof(Ticket, title_id)], sizeof(Ticket::title_id), iv);
  if (iosc.Decrypt(HLE::IOSC::HANDLE_COMMON_KEY, iv, &m_bytes[offsetof(Ticket, title_key)],
                   key.size(), key.data(), PID_ES) != HLE::IPC_SUCCESS)
    return std::nullopt;
  return key;
}

std::optional<std::array<u8, 16>> TicketReader::GetTitleKey() const
{
  if (!IsValid())
    return std::nullopt;
''')
    out[name] = s
    d = prefix + 'DiscIO/'
    name = d + 'VolumeWii.cpp'
    s = rep(files[name], '        return Common::AES::CreateContextDecrypt(ticket.GetTitleKey().data());',
            '''        const auto key = ticket.GetTitleKey();
        if (!key)
          return nullptr;
        return Common::AES::CreateContextDecrypt(key->data());''')
    out[name] = rep(s, '  if (m_has_hashes && m_has_encryption &&', '''  if (m_has_encryption && !partition_details.key->get())
    return false;
  if (m_has_hashes && m_has_encryption &&''')
    name = d + 'VolumeWad.cpp'
    s = rep(files[name], '  auto context = Common::AES::CreateContextDecrypt(ticket.GetTitleKey().data());',
            '''  const auto key = ticket.GetTitleKey();
  if (!key)
    return false;
  auto context = Common::AES::CreateContextDecrypt(key->data());''')
    out[name] = sub(s, r'IOS::ES::TicketReader VolumeWAD::GetTicketWithFixedCommonKey\(\) const.*?(?=std::string VolumeWAD::GetGameID)',
                    '''IOS::ES::TicketReader VolumeWAD::GetTicketWithFixedCommonKey() const
{
  return m_ticket;
}

''')
    name = d + 'WIABlob.cpp'
    out[name] = rep(files[name], '    partition_entry.partition_key = ticket.GetTitleKey();',
                    '''    const auto key = ticket.GetTitleKey();
    if (!key)
      return ConversionResultCode::ReadFailed;
    partition_entry.partition_key = *key;''')
    name = d + 'DirectoryBlob.h'
    s = rep(files[name], 'const std::array<u8, VolumeWii::AES_KEY_SIZE>& GetKey()',
            'const std::optional<std::array<u8, VolumeWii::AES_KEY_SIZE>>& GetKey()')
    s = rep(s, 'std::array<u8, VolumeWii::AES_KEY_SIZE> m_key{};',
            'std::optional<std::array<u8, VolumeWii::AES_KEY_SIZE>> m_key;')
    out[name] = rep(s, '#pragma once', '#pragma once\n\n#include <optional>') if '#include <optional>' not in s else s
    name = d + 'DirectoryBlob.cpp'
    s = rep(files[name], '    partition->SetKey(ticket.GetTitleKey());',
            '''  {
    if (const auto key = ticket.GetTitleKey())
      partition->SetKey(*key);
  }''')
    s = rep(s, '  return m_encryption_cache.EncryptGroups(', '''  if (!it->second.GetKey())
    return false;
  return m_encryption_cache.EncryptGroups(''')
    out[name] = rep(s, 'partition_data_decrypted_size, it->second.GetKey());',
                    'partition_data_decrypted_size, *it->second.GetKey());')
    name = ios + 'WFS/WFSI.cpp'
    s = sub(files[name], r'    if \(m_patch_type == PatchType::PATCH_TYPE_2\)\n    \{\n      const std::string content_dir.*?(?=    if \(!ES::IsValidTMDSize)',
            '    m_aes_ctx.reset();\n', 1)
    original = files[name]
    start = original.index('    if (m_patch_type == PatchType::PATCH_TYPE_2)')
    end = original.index('    if (!ES::IsValidTMDSize', start)
    s = rep(s, '    m_aes_ctx = Common::AES::CreateContextDecrypt(ticket.GetTitleKey(m_ios.GetIOSC()).data());',
            '''    const auto key = ticket.GetTitleKey(m_ios.GetIOSC());
    if (!key)
    {
      return_error_code = IPC_EINVAL;
      break;
    }
    m_aes_ctx = Common::AES::CreateContextDecrypt(key->data());
''' + original[start:end].rstrip())
    out[name] = rep(s, '    std::vector<u8> decrypted(input_size);', '''    if (!m_aes_ctx)
    {
      return_error_code = IPC_EINVAL;
      break;
    }
    std::vector<u8> decrypted(input_size);''')


def identity(files, out):
    name = ios + 'ES/Identity.cpp'
    out[name] = sub(files[name], r'IPCReply ESDevice::GetDeviceCertificate\(.*?(?=ReturnCode ESCore::VerifySign)',
                    '''IPCReply ESDevice::GetDeviceCertificate(const IOCtlVRequest&)
{
  return IPCReply(ES_EINVAL);
}

IPCReply ESDevice::Sign(const IOCtlVRequest&)
{
  return IPCReply(ES_EINVAL);
}

''')
    name = prefix + 'Core/HW/WiiSave.cpp'
    s = sub(files[name], r'constexpr std::array<u8, 0x10> s_sd_initial_iv.*?;\n', '')
    s = sub(s, r'class DataBinStorage final : public Storage.*?(?=StoragePointer MakeNandStorage)',
            '''class DataBinStorage final : public Storage
{
public:
  bool SaveExists() const override { return false; }
  bool EraseSave() override { return false; }
  std::optional<Header> ReadHeader() override { return {}; }
  std::optional<BkHeader> ReadBkHeader() override { return {}; }
  std::optional<std::vector<SaveFile>> ReadFiles() override { return {}; }
  bool WriteHeader(const Header&) override { return false; }
  bool WriteBkHeader(const BkHeader&) override { return false; }
  bool WriteFiles(std::span<const SaveFile>) override { return false; }
};

''')
    out[name] = sub(s, r'StoragePointer MakeDataBinStorage\(.*?\n}\n',
                    '''StoragePointer MakeDataBinStorage(IOS::HLE::IOSC*, const std::string&, const char*)
{
  return StoragePointer{new DataBinStorage{}};
}
''')
    name = prefix + 'Core/WiiRoot.cpp'
    s = rep(files[name], '#include "Core/HW/WiiSave.h"', '#include "Core/HW/WiiSave.h"\n#include "Core/HW/WiiSaveStructs.h"')
    out[name] = rep(s, '    WiiSave::Copy(user_save.get(), backup_save.get());',
                    '''    if (user_save->SaveExists() &&
        WiiSave::Copy(user_save.get(), backup_save.get()) != WiiSave::CopyResult::Success)
    {
      ERROR_LOG_FMT(CORE, "Wii backup unavailable, keeping the existing save");
      continue;
    }''')
    name = ios + 'ES/TitleManagement.cpp'
    s = rep(files[name], '  ReturnCode ret =\n      iosc.CreateObject(handle, IOSC::TYPE_SECRET_KEY, IOSC::ObjectSubType::AES128, PID_ES);',
            '''  const ES::TicketReader ticket(ticket_bytes);
  if (!ticket.IsValid() || ticket.GetCommonKeyIndex() != 0 ||
      ticket.GetConsoleType() != IOSC::ConsoleType::Retail)
    return ES_INVALID_TICKET;
  ReturnCode ret =
      iosc.CreateObject(handle, IOSC::TYPE_SECRET_KEY, IOSC::ObjectSubType::AES128, PID_ES);''')
    out[name] = sub(s, r'  const u8 index = ticket_bytes\[offsetof\(ES::Ticket, common_key_index\)\];.*?(?=\n})',
                    '''  ret = iosc.ImportSecretKey(*handle, IOSC::HANDLE_COMMON_KEY, iv.data(),
                             &ticket_bytes[offsetof(ES::Ticket, title_key)], PID_ES);
  if (ret != IPC_SUCCESS)
    iosc.DeleteObject(*handle, PID_ES);
  return ret;''')
    name = ios + 'ES/ES.cpp'
    s = rep(files[name], '  // Create the handle and return it.', '''  const ES::TicketReader selected_ticket(ticket_bytes);
  if (!selected_ticket.IsValid() || selected_ticket.GetCommonKeyIndex() != 0 ||
      selected_ticket.GetConsoleType() != IOSC::ConsoleType::Retail)
    return ES_INVALID_TICKET;
  // Create the handle and return it.''')
    out[name] = sub(s, r'  const u32 owner_uid = uid >= FIRST_PPC_UID.*?(?=  return m_ios.GetIOSC\(\).ImportSecretKey\(\*handle, IOSC::COMMON_KEY_HANDLES\[index\]).*?(?=\n})',
                    '''  ret = m_ios.GetIOSC().ImportSecretKey(*handle, IOSC::HANDLE_COMMON_KEY, iv.data(),
                                        &ticket_bytes[offsetof(ES::Ticket, title_key)], PID_ES);
  if (ret == IPC_SUCCESS)
  {
    const u32 owner_uid = uid >= FIRST_PPC_UID ? PID_PPCBOOT : uid;
    ret = m_ios.GetIOSC().SetOwnership(*handle, 1 << owner_uid, PID_ES);
  }
  if (ret != IPC_SUCCESS)
    m_ios.GetIOSC().DeleteObject(*handle, PID_ES);
  return ret;''')


def plugin(files, out):
    name = 'native/cores/dolphin/android/embedded.cpp'
    s = '#include "Core/IOS/PlayerWiiKey.h"\n' + files[name]
    s = rep(s, 'bool wii, int seats, void* window)\n      : wii_', '''bool wii, int seats, void* window,
          const uint8_t* retail = nullptr, size_t count = 0, bool solo = false)
      : wii_''')
    s = rep(s, '    leased_ = true;', '''    leased_ = true;
    if (wii && !personal_.Open(retail, count, solo, seats)) {
      error = "Embedded Wii requires a verified local retail key and single-player mode";
      return;
    }''')
    s = rep(s, '    if (leased_) runtime_active = false;', '''    personal_.Close();
    if (leased_) runtime_active = false;''')
    s = rep(s, '  bool leased_ = false;', '''  IOS::HLE::PlayerWii::Session personal_;
  bool leased_ = false;''')
    for function in ('size_t stateSize(void* p)', 'int save(void* p, uint8_t* out, size_t size)',
                     'int load(void* p, const uint8_t* in, size_t size)'):
        s = rep(s, function + ' {', function + ' {\n  if (IOS::HLE::PlayerWii::Session::Current()) return 0;')
    s = rep(s, 'e8c4246-arm64-jit2-v18-opengl', 'e8c4246-arm64-jit2-v18-opengl-personal-v1')
    s += '''
extern "C" __attribute__((visibility("default"))) void* emufii_dolphin_open_personal_v1(
    const char* game, const char* user, const char* sys, int solo, int seats, void* window,
    const uint8_t* retail, size_t count, char* error, size_t size) {
  if (!game || !user || !sys || !error || !size) return nullptr;
  auto r = std::make_unique<Runtime>(game, user, sys, true, seats, window, retail, count, solo == 1);
  if (!r->error.empty()) {
    std::snprintf(error, size, "%s", r->error.c_str());
    return nullptr;
  }
  return r.release();
}
'''
    out[name] = s


def verify(outputs):
    expected = {}
    for line in (ROOT / 'overlay.sha256').read_text(encoding='ascii').splitlines():
        digest, name = line.split()
        expected[name] = digest
    if set(expected) != set(outputs):
        raise ValueError('Unexpected overlay paths')
    for name, text in outputs.items():
        if hashlib.sha256(text.encode('utf-8')).hexdigest() != expected[name]:
            raise ValueError('Unexpected output: ' + name)


def outside(path, roots):
    dest = path.resolve()
    if any(dest.is_relative_to(base.resolve()) for base in roots):
        raise ValueError('Use a separate output directory')
    return dest


def write_vfs(path, overlay, dolphin, app, names):
    roots = []
    for name in sorted(names):
        source = dolphin if name.startswith(prefix) else app
        roots.append({'type': 'file', 'name': (source.resolve() / name).as_posix(),
                      'external-contents': (overlay / name).as_posix()})
    vfs = {'version': 0, 'case-sensitive': 'false' if os.name == 'nt' else 'true',
           'use-external-names': 'false', 'roots': roots}
    with path.open('x', encoding='utf-8', newline='\n') as stream:
        json.dump(vfs, stream, indent=2)
        stream.write('\n')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('dolphin', type=Path)
    parser.add_argument('app', type=Path)
    parser.add_argument('overlay', type=Path)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--prepared', action='store_true')
    parser.add_argument('--vfs', type=Path)
    args = parser.parse_args()
    protected = (args.app, args.dolphin, ROOT)
    overlay = outside(args.overlay, protected)
    vfs = outside(args.vfs, (*protected, overlay)) if args.vfs else None
    files = sources(args.dolphin, args.app, args.prepared)
    out = {}
    if args.prepared:
        for line in (ROOT / 'overlay.sha256').read_text(encoding='ascii').splitlines():
            _, name = line.split()
            if name.startswith(prefix):
                out[name] = (args.dolphin / name).read_bytes().decode('utf-8')
    else:
        ios_key(files, out)
        state(files, out)
        identity(files, out)
        tickets(files, out)
    plugin(files, out)
    verify(out)
    if args.check:
        names = {path.relative_to(overlay).as_posix() for path in overlay.rglob('*') if path.is_file()}
        if names != set(out):
            raise ValueError('Unexpected overlay contents')
        for name, text in out.items():
            path = overlay / name
            if not path.resolve().is_relative_to(overlay) or path.read_bytes() != text.encode('utf-8'):
                raise ValueError('Overlay differs: ' + name)
        print(f'Verified {len(files)} inputs and {len(out)} overlays')
    else:
        overlay.mkdir(parents=True, exist_ok=False)
        for name, text in out.items():
            dest = overlay / name
            if not dest.resolve().is_relative_to(overlay):
                raise ValueError('Invalid output')
            dest.parent.mkdir(parents=True, exist_ok=True)
            with dest.open('xb') as output:
                output.write(text.encode('utf-8'))
        print(f'Verified {len(files)} inputs, prepared {len(out)} overlays')
    if vfs:
        write_vfs(vfs, overlay, args.dolphin, args.app, out)


if __name__ == '__main__':
    main()
