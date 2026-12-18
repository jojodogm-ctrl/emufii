#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace gamemusic {

class Source {
public:
  virtual ~Source() = default;
  virtual int64_t size() const = 0;
  // Fills exactly length bytes or fails; reads past the end fail.
  virtual bool read(int64_t offset, void* destination, size_t length) = 0;
};

std::shared_ptr<Source> openFile(const std::string& path);
std::shared_ptr<Source> openDescriptor(int fd);
std::shared_ptr<Source> slice(std::shared_ptr<Source> parent, int64_t offset, int64_t size);

struct Entry {
  std::string path;  // inside the image, '/'-separated, no leading slash
  int64_t offset = 0;
  int64_t size = 0;
};

class Container {
public:
  virtual ~Container() = default;
  virtual const char* format() const = 0;
  virtual const std::vector<Entry>& files() const = 0;
  virtual std::shared_ptr<Source> open(const Entry& entry) = 0;
  const Entry* find(const std::string& path) const;

protected:
  virtual const Entry* findFolded(const std::string& path) const;
};

// Null when the image is not one of the supported layouts.
std::unique_ptr<Container> openContainer(std::shared_ptr<Source> image);


// The player's own BootMii keys.bin or otp.bin, or the common key cut from one: Wii partitions cannot be read
// without it. Returns where the key sits in those bytes, -1 when they do not hold it.
int validatedWiiKeyOffset(const uint8_t* data, size_t size);
int setWiiKeys(const uint8_t* data, size_t size);

struct Track {
  std::string file;
  int subsong = 0;
  std::string title;
  int sampleRate = 0;
  int channels = 0;
  int64_t samples = 0;
  bool loops = false;
  int64_t loopStart = 0;
  int64_t loopEnd = 0;
  std::string codec;
  // Linear gain bringing the track to the app's level, measured on its opening; 1 when unmeasured.
  float gain = 1;

  double seconds() const { return sampleRate > 0 ? double(samples) / sampleRate : 0; }
};

// Music only: a stream that loops, or one long enough not to be a sound effect.
std::vector<Track> scanAlbum(Container& container);

class Player {
public:
  Player(Container& container, const Track& track, bool loopForever);
  ~Player();
  Player(const Player&) = delete;
  Player& operator=(const Player&) = delete;

  bool ok() const;
  int sampleRate() const;
  // Interleaved stereo 16-bit; returns frames written, 0 at the end.
  int render(int16_t* stereo, int frames);
  void seek(int64_t sample);
  int64_t position() const;

private:
  struct State;
  std::unique_ptr<State> state_;
};

} // namespace gamemusic
