FROM maven:3.9.14-eclipse-temurin-17 AS builder

ARG GIT_REVISION=docker

# Use GBIF's Maven mirror
RUN mkdir -p /root/.m2
COPY package/docker/m2-settings.xml /root/.m2/settings.xml

WORKDIR /usr/src/ipt
COPY pom.xml .
COPY src src
# Set the build number (shown in the footer) from the provided Git revision
RUN perl -pi -e 's(\${buildNumber})('${GIT_REVISION}')' src/main/resources/application.properties && \
    mvn -DskipTests install && \
    rm target/*.war && mv target/ipt-* target/ipt

FROM tomcat:11.0.22-jdk17-temurin
LABEL maintainers="Mikhail Podolskiy <mpodolskiy@gbif.org>, Matthew Blissett <mblissett@gbif.org>"

# Argument for IPT name
ARG IPT_NAME=ROOT

ENV IPT_DATA_DIR=/srv/ipt
# Log to the console as well, so "docker logs" and other container tools see the IPT's log
ENV IPT_LOG_CONSOLE=true
ENV TOMCAT_GROUP=tomcat
ENV TOMCAT_USER=tomcat

# Create user and group
RUN groupadd -r $TOMCAT_GROUP && useradd -r -g $TOMCAT_GROUP -m $TOMCAT_USER

# Set ownership of the directories to tomcat user
RUN chown -R $TOMCAT_GROUP:$TOMCAT_USER /usr/local/tomcat && \
    chmod -R 755 /usr/local/tomcat

# Expose IPT data volume
RUN mkdir -p $IPT_DATA_DIR \
      && chown -R $TOMCAT_GROUP:$TOMCAT_USER $IPT_DATA_DIR
VOLUME $IPT_DATA_DIR

# Copy the built WAR file to Tomcat webapps directory
COPY --from=builder --chown=$TOMCAT_GROUP:$TOMCAT_USER /usr/src/ipt/target/ipt /usr/local/tomcat/webapps/${IPT_NAME}

# Modify maxParameterCount in server.xml
RUN sed -i 's/maxParameterCount="1000"/maxParameterCount="10000"/g' /usr/local/tomcat/conf/server.xml

# Switch to tomcat user for running the container
USER $TOMCAT_USER

EXPOSE 8080
CMD ["catalina.sh", "run"]

# Example for customizing the IPT in the Docker build
# (Many approaches are possible, such as changing the CSS, about.ftl etc).
#RUN curl -LSsfo /usr/local/tomcat/webapps/${IPT_NAME}/images/BID-v2.png https://cloud.gbif.org/bid/images/BID-v2.png \
#    && perl -pi -e 's[GBIF-2015-standard-ipt.png][BID-v2.png]' /usr/local/tomcat/webapps/${IPT_NAME}/WEB-INF/pages/inc/menu.ftl
