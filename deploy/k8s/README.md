# z-llm-agent k8s 部署资产

本目录只提供可复现的部署清单：**不代跑、不改生产集群**。镜像构建后按 lead 仓 `006_部署方案/012_镜像供给纪律.md` 导入目标节点 containerd，并经 z-ops 通道发布。

当前清单镜像 tag 为 `z-llm-agent:20270102-fb7960179f`（以下单时的 main sha 生成）；在构建镜像后按最终 main sha 更新 tag 再导入，清单与节点 containerd 标签必须逐字一致。

## 端口（NodePort → 容器）

- `http`: `32109 -> 9098`

## 备注

- Dockerfile 为 `deploy/Dockerfile`（jar 路径已修正为 `z-llm-agent-proxy/target/z-llm-agent-proxy.jar`）。
- 镜像内需具备被代理的 CLI agent 可执行文件，或自行扩展底座镜像挂载它们；否则 /v1/cli-agents 为空。
