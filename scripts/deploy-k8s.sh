#!/usr/bin/env bash
# ================================================================
# deploy-k8s.sh — Deploy PoC to local Kubernetes (kind/minikube)
# Epic 2.1 — Target Architecture on Kubernetes
# ================================================================
set -euo pipefail

GREEN='\033[0;32m'; YELLOW='\033[1;33m'; BLUE='\033[0;34m'; BOLD='\033[1m'; NC='\033[0m'
log()   { echo -e "${BLUE}[K8S]${NC}  $*"; }
ok()    { echo -e "${GREEN}[OK]${NC}   $*"; }
warn()  { echo -e "${YELLOW}[WARN]${NC} $*"; }

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
K8S_DIR="${PROJECT_ROOT}/kogito/src/main/resources/k8s"

# ── Detect k8s tool ───────────────────────────────────────────
if command -v kind &>/dev/null; then
  K8S_TOOL="kind"
elif command -v minikube &>/dev/null; then
  K8S_TOOL="minikube"
else
  echo "No kind or minikube found" >&2; exit 1
fi

# ── Create cluster if needed ──────────────────────────────────
echo -e "\n${BOLD}─── Kubernetes Setup (${K8S_TOOL}) ───${NC}"

if [[ "$K8S_TOOL" == "kind" ]]; then
  if ! kind get clusters 2>/dev/null | grep -q "poc-cluster"; then
    log "Creating kind cluster 'poc-cluster'..."
    cat <<EOF | kind create cluster --name poc-cluster --config=-
kind: Cluster
apiVersion: kind.x-k8s.io/v1alpha4
nodes:
- role: control-plane
  kubeadmConfigPatches:
  - |
    kind: InitConfiguration
    nodeRegistration:
      kubeletExtraArgs:
        node-labels: "ingress-ready=true"
  extraPortMappings:
  - containerPort: 80
    hostPort: 80
    protocol: TCP
  - containerPort: 443
    hostPort: 443
    protocol: TCP
- role: worker
- role: worker
containerdConfigPatches:
- |-
  [plugins."io.containerd.grpc.v1.cri".registry]
    [plugins."io.containerd.grpc.v1.cri".registry.mirrors]
      [plugins."io.containerd.grpc.v1.cri".registry.mirrors."localhost:5000"]
        endpoint = ["http://localhost:5000"]
EOF
    ok "kind cluster created"
  else
    ok "kind cluster 'poc-cluster' already exists"
  fi

  # Install nginx ingress
  kubectl apply -f https://raw.githubusercontent.com/kubernetes/ingress-nginx/main/deploy/static/provider/kind/deploy.yaml
  kubectl wait --namespace ingress-nginx \
    --for=condition=ready pod \
    --selector=app.kubernetes.io/component=controller \
    --timeout=90s

elif [[ "$K8S_TOOL" == "minikube" ]]; then
  if ! minikube status 2>/dev/null | grep -q "Running"; then
    log "Starting minikube..."
    minikube start --driver=docker --cpus=4 --memory=6g \
      --insecure-registry="localhost:5000"
    minikube addons enable ingress
    ok "minikube started"
  else
    ok "minikube already running"
  fi
fi

kubectl cluster-info
ok "Kubernetes cluster ready"

# ── Apply manifests ───────────────────────────────────────────
echo -e "\n${BOLD}─── Applying Kubernetes Manifests ───${NC}"

log "Applying namespaces and RBAC..."
kubectl apply -f "${K8S_DIR}/00-namespaces-rbac.yml"

log "Applying secrets and configmaps..."
kubectl apply -f "${K8S_DIR}/01-secrets-configmaps.yml"

log "Applying deployments..."
kubectl apply -f "${K8S_DIR}/02-deployments.yml"

# ── Wait for deployments ──────────────────────────────────────
echo -e "\n${BOLD}─── Waiting for Deployments ───${NC}"

log "Waiting for Kogito deployment..."
kubectl rollout status deployment/kogito-loan-process \
  --namespace=kogito-poc --timeout=180s
ok "Kogito deployment ready"

log "Waiting for Camunda 7 deployment..."
kubectl rollout status deployment/camunda7-loan-process \
  --namespace=camunda7-poc --timeout=180s
ok "Camunda 7 deployment ready"

# ── Show status ───────────────────────────────────────────────
echo -e "\n${BOLD}─── Deployment Status ───${NC}"
kubectl get pods -n kogito-poc
kubectl get pods -n camunda7-poc

echo ""
ok "Kubernetes deployment complete"
echo "  Kogito API  : http://kogito.poc.local/api/loans"
echo "  Add to /etc/hosts: 127.0.0.1 kogito.poc.local"
