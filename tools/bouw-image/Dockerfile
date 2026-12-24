# Bouwomgeving voor Corunner: JDK 17, adb en Android SDK 37.
FROM wristfield-horloge:lokaal
RUN yes | /opt/sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=/opt/sdk --licenses >/dev/null \
 && /opt/sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=/opt/sdk "platforms;android-37.0" "build-tools;36.0.0" >/dev/null \
 && ls /opt/sdk/platforms /opt/sdk/build-tools
ENV ANDROID_HOME=/opt/sdk
