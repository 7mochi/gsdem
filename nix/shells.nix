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
          libpulseaudio
          libx11
          libxcursor
          libxext
          libxi
          libxinerama
          libxkbcommon
          libxrandr
          libxxf86vm
          mesa
          stdenv.cc.cc.lib
          wayland
        ];
    in
    {
      devShells.default = pkgs.mkShell {
        packages = with pkgs; [
          jdk25
          nixfmt
        ];

        JAVA_HOME = "${pkgs.jdk25}";
        LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath runtimeLibs;

        shellHook = ''
          echo "gsdem"
          echo "  ./gradlew check"
          echo "  ./gradlew :ui:run --args=\"--demo FILE --game DIR\""
        '';
      };
    };
}
