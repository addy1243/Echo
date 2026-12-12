# VLC 3.0.24 for Windows x64

Echo ships libvlc, libvlccore, 360 plugin DLLs and two libbluray JARs from the pinned Windows ZIP. The standalone player and its Breakpad integration are excluded. VLC COPYING and AUTHORS travel with the runtime. Open VLC-NOTICES.zip for notices.txt, review.json, original license texts, IDL sources, module mappings and version evidence.

## Review evidence

- Both core DLLs identify revision 3.0.24-rc1-0-g6de05adcba from the release tarball. The recorded configure line enables merged FFmpeg and Windows contrib. The source rules, module hashes and transitive candidates are in windows-components.json.
- [Release symbol audit](https://github.com/addy1243/Echo/actions/runs/49031659450) matched all 362 DLL debug-link CRCs against the checksummed VideoLAN symbol set. GNU objdump provided compilation paths except for libass and FreeType. Embedded build paths in those two matched symbol files identified libass, FreeType, HarfBuzz, FriBidi, iconv, fontconfig and zlib.
- Build paths identify GCC 6.4.0 libgcc and MinGW-w64 14.0.0 CRT. The source package includes both releases, including GCC COPYING.RUNTIME and the MinGW runtime notice. The Windows build uses FluidLite. Core uses Windows IdnToAscii. The optional Tiger renderer flag is absent.
- The release recipes pin 105 contrib inputs by SHA-512 and three by Git revision. For Git inputs the source package uses uncompressed Git archives and verifies the tar hash independently of XZ settings. Original compressed hashes remain in vlc-contrib.json. The Windows source set includes optional dependencies. Some components are embedded in upstream archives.
- This review used released binaries, matching symbols, source checksums, version markers and build rules. VideoLAN's complete static link map was unavailable. This is not a byte-for-byte rebuild.

## Rebuilding

Run scripts/prepare_windows_sources.py on Windows to restore pinned inputs. Extract the VLC source and put the contrib originals in contrib/tarballs. For the three Git inputs, compress the .tar files with xz and write their listed revisions to the corresponding .githash files. Follow extras/package/win32/build.sh for the x86_64-w64-mingw32 target using the configure options in versions.json. Upstream patches and contrib make rules are in the VLC source tarball. For a modified runtime, review and update the archive digest, inventories, notices and source pins before distribution.
