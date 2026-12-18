#pragma once

#include <functional>
#include <mutex>
#include <unordered_map>

#include "gamemusic/gamemusic.h"

namespace gamemusic {

inline uint32_t be32(const uint8_t* p) { return uint32_t(p[0]) << 24 | uint32_t(p[1]) << 16 | uint32_t(p[2]) << 8 | p[3]; }
inline uint16_t le16(const uint8_t* p) { return uint16_t(p[0] | p[1] << 8); }
inline uint32_t le32(const uint8_t* p) { return uint32_t(p[0]) | uint32_t(p[1]) << 8 | uint32_t(p[2]) << 16 | uint32_t(p[3]) << 24; }
inline uint64_t le64(const uint8_t* p) { return uint64_t(le32(p)) | uint64_t(le32(p + 4)) << 32; }

class ListedContainer : public Container {
public:
  using Opener = std::function<std::shared_ptr<Source>(const Entry&)>;
  ListedContainer(const char* format, std::shared_ptr<Source> image, std::vector<Entry> files, Opener opener = {})
      : format_(format), image_(std::move(image)), files_(std::move(files)), opener_(std::move(opener)) {}
  const char* format() const override { return format_; }
  const std::vector<Entry>& files() const override { return files_; }
  std::shared_ptr<Source> open(const Entry& entry) override {
    return opener_ ? opener_(entry) : slice(image_, entry.offset, entry.size);
  }

private:
  const Entry* findFolded(const std::string& path) const override;

  const char* format_;
  std::shared_ptr<Source> image_;
  const std::vector<Entry> files_;
  Opener opener_;
  mutable std::once_flag indexReady_;
  mutable std::unordered_map<std::string, size_t> fileIndex_;
};

std::unique_ptr<Container> openGameCube(const std::shared_ptr<Source>& image);
std::unique_ptr<Container> openNintendoDs(const std::shared_ptr<Source>& image);
std::unique_ptr<Container> openNintendo3ds(const std::shared_ptr<Source>& image);
std::unique_ptr<Container> openIso9660(const std::shared_ptr<Source>& image);
std::unique_ptr<Container> openGba(const std::shared_ptr<Source>& image);
std::unique_ptr<Container> openWii(const std::shared_ptr<Source>& image);
std::unique_ptr<Container> openWiiU(const std::shared_ptr<Source>& image);
enum class JingleReadResult { Unsupported, Missing, Error, Found };
JingleReadResult readWiiUJingle(const std::shared_ptr<Source>& image, std::vector<uint8_t>& bytes);
std::unique_ptr<Container> openChd(const std::shared_ptr<Source>& image);
std::shared_ptr<Source> openCso(const std::shared_ptr<Source>& image);

// False until setWiiKeys took a key.
bool wiiCommonKey(uint8_t key[16]);
// setWiiKeys against another SHA-256: the tests run on a made-up key.
int setWiiKeys(const uint8_t* data, size_t size, const uint8_t expected[32]);

// The STRM streams of every SDAT archive among the files, as extra entries named after the SDAT's symbols.
void addSdatStreams(Source& image, std::vector<Entry>& files);

} // namespace gamemusic
