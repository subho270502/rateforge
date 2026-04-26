#!/bin/sh
# ----------------------------------------------------------------------------
# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements. See NOTICE file
# for additional information.
# Maven Wrapper launch script - simplified version
# ----------------------------------------------------------------------------

if [ -z "$JAVA_HOME" ] ; then
  JAVACMD=`which java`
else
  JAVACMD="$JAVA_HOME/bin/java"
fi

BASE_DIR=`dirname "$0"`
MAVEN_WRAPPER_JAR="$BASE_DIR/.mvn/wrapper/maven-wrapper.jar"
MAVEN_WRAPPER_PROPERTIES="$BASE_DIR/.mvn/wrapper/maven-wrapper.properties"

if [ -f "$MAVEN_WRAPPER_JAR" ]; then
    exec "$JAVACMD" \
      -classpath "$MAVEN_WRAPPER_JAR" \
      "-Dmaven.multiModuleProjectDirectory=${BASE_DIR}" \
      org.apache.maven.wrapper.MavenWrapperMain "$@"
else
    exec mvn "$@"
fi
