#!/bin/bash

# 작업 디렉토리를 /home/ec2-user/app으로 변경
cd /home/ec2-user/app

DOCKER_APP_NAME=spring
DOCKER_COMPOSE=/usr/local/bin/docker-compose
DEPLOY_LOG=/home/ec2-user/deploy.log
# 새 컨테이너가 응답할 때까지 기다리는 최대 시간(초). appspec.yml의 hook timeout보다 충분히 작아야 한다
HEALTH_TIMEOUT=120
# 컨테이너 종료 시 SIGTERM 후 기다리는 시간(초). 메타데이터 실행기의 graceful shutdown(30s)보다 길게 둔다
STOP_TIMEOUT=40

now() {
  date +%Y-%m-%d\ %H:%M:%S
}

log() {
  echo "$1 : $(now)" >> $DEPLOY_LOG
}

# 성공·실패 모두 배포 단위를 구분할 수 있도록 종료 시각과 구분선을 남긴다
end_log() {
  echo "배포 종료  : $(now)" >> $DEPLOY_LOG
  echo "===================== $1 =====================" >> $DEPLOY_LOG
  echo >> $DEPLOY_LOG
}

# 새 컨테이너가 HTTP 요청에 응답할 때까지 대기한다.
# /actuator/health도 인증이 필요하므로 401/403 같은 4xx 응답도 기동 완료로 보고, 무응답(000)이나 5xx만 실패로 본다.
# curl·sleep에 걸린 시간까지 반영되도록 bash 내장 $SECONDS로 실제 경과 시간을 잰다.
wait_for_http() {
  local port=$1
  local deadline=$((SECONDS + HEALTH_TIMEOUT))
  while [ $SECONDS -lt $deadline ]; do
    code=$(curl -s -o /dev/null -m 3 -w '%{http_code}' "http://localhost:${port}/actuator/health")
    if [ "$code" != "000" ] && [ "$code" -lt 500 ]; then
      return 0
    fi
    sleep 5
  done
  return 1
}

# 실행중인 blue가 있으면 green을, 없으면 blue를 새로 띄운다
EXIST_BLUE=$(sudo docker ps --filter "name=${DOCKER_APP_NAME}-blue" --filter "status=running" -q)
if [ -z "$EXIST_BLUE" ]; then
  NEW=blue;  OLD=green; NEW_PORT=8081
else
  NEW=green; OLD=blue;  NEW_PORT=8082
fi

echo "배포 시작일자 : $(now)" >> $DEPLOY_LOG
log "${NEW} 배포 시작"

# 빌드·기동에 실패하면 기존 컨테이너를 내리지 않고 배포를 실패로 끝낸다
if ! sudo $DOCKER_COMPOSE -p ${DOCKER_APP_NAME}-${NEW} -f docker-compose.${NEW}.yml up -d --build; then
  log "${NEW} 빌드/기동 실패 - ${OLD} 유지, 배포 중단"
  end_log "배포 실패"
  exit 1
fi

# 새 컨테이너가 응답하지 않으면 새 컨테이너만 정리하고 기존 컨테이너를 유지한다 (앱 로그는 /home/ec2-user/logs/${NEW}에 남는다)
if ! wait_for_http $NEW_PORT; then
  log "${NEW} 응답 없음(${HEALTH_TIMEOUT}s) - ${NEW} 제거, ${OLD} 유지, 배포 중단"
  sudo $DOCKER_COMPOSE -p ${DOCKER_APP_NAME}-${NEW} -f docker-compose.${NEW}.yml down -t $STOP_TIMEOUT
  end_log "배포 실패"
  exit 1
fi
log "${NEW} 응답 확인"

log "${OLD} 중단 시작"
sudo $DOCKER_COMPOSE -p ${DOCKER_APP_NAME}-${OLD} -f docker-compose.${OLD}.yml down -t $STOP_TIMEOUT
# compose 프로젝트 이름이 달라 down으로 내려가지 않은 컨테이너도 SIGTERM으로 정상 종료시킨 뒤 제거한다 (rm -f는 즉시 SIGKILL이라 쓰지 않는다)
sudo docker stop -t $STOP_TIMEOUT ${DOCKER_APP_NAME}-${OLD} > /dev/null 2>&1
sudo docker rm ${DOCKER_APP_NAME}-${OLD} > /dev/null 2>&1
# 베이스 이미지 캐시까지 지우지 않도록 태그 없는 이미지만 정리한다
sudo docker image prune -f
log "${OLD} 중단 완료"

end_log "배포 완료"
