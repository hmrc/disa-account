/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package uk.gov.hmrc.disaaccount

import play.api.{Configuration, Environment}
import play.api.inject.{Binding, Module => AppModule}

import java.time.Clock
import uk.gov.hmrc.disaaccount.config.*
import uk.gov.hmrc.disaaccount.controllers.actions.*
import uk.gov.hmrc.disaaccount.validators.{RegexZReferenceValidator, ZReferenceValidator}

class Module extends AppModule {

  override def bindings(
    environment: Environment,
    configuration: Configuration
  ): Seq[Binding[_]] = {
    val initialiser = if (configuration.get[Boolean]("create-internal-auth-token-on-start")) {
      bind[InternalAuthTokenInitialiser].to[InternalAuthTokenInitialiserImpl]
    } else {
      bind[InternalAuthTokenInitialiser].to[NoOpInternalAuthTokenInitialiser]
    }
    Seq(
      bind[Clock].toInstance(Clock.systemDefaultZone),
      bind[AppInitialiser].toSelf.eagerly(),
      bind[AgentAuthAction].to[AgentAuthActionImpl],
      bind[AgentPreferencesGetAction].to[AgentPreferencesGetActionImpl],
      bind[AgentPreferencesSetAction].to[AgentPreferencesSetActionImpl],
      bind[ZReferenceValidator].to[RegexZReferenceValidator],
      initialiser
    )
  }
}
