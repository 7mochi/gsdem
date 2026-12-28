{
  perSystem =
    { pkgs, ... }:
    let
      runtimeLibs =
        with pkgs;
        [
          fontconfig
          freetype
          glfw
          openal
        ]
        ++ pkgs.lib.optionals pkgs.stdenv.hostPlatform.isLinux [
          alsa-lib
          libGL
          libdrm
          libpulseaudio
          libx11
          libxcursor
          libxext
          libxi
          libxinerama
          libxkbcommon
          libxrandr
          libxxf86vm
          libva
          mesa
          systemdMinimal
          stdenv.cc.cc.lib
          wayland
        ];
    in
    {
      devShells.default = pkgs.mkShell {
        packages = with pkgs; [
          ffmpeg-headless
          jdk25
          just
          nixfmt
        ];

        JAVA_HOME = "${pkgs.jdk25}";
        LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath runtimeLibs;

        shellHook = ''
          echo "gsdem dev shell"
          just --list
        '';
      };
    };
}
